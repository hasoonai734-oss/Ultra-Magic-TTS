package app.futuremagic.tts;
import android.media.AudioFormat;
import android.os.*;
import android.speech.tts.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
public class Engine extends RouterService {
    private final SpeechSession generation=new SpeechSession();
    private final Object activeLock=new Object();
    private TextToSpeech active;
    private final Map<String,TextToSpeech> clients=new ConcurrentHashMap<>();
    private final Map<TextToSpeech,String> voiceConfig=new HashMap<>();
    private final AtomicLong requestIds=new AtomicLong();
    private volatile long currentRequest;
    private volatile long requestStarted;
    private volatile int currentCaller;
    private volatile long lastStopElapsed;
    private static final class OutputClosed extends IOException { final int code; OutputClosed(int code){super("output-closed code="+code);this.code=code;} }
    private final class Output {
        final SynthesisCallback callback;final int token;final boolean paced;
        long accepted,firstAt;int rate;
        boolean started;
        Output(SynthesisCallback callback,int token){this.callback=callback;this.token=token;this.paced=!callback.getClass().getSimpleName().contains("FileSynthesis");}
        void begin(int sourceRate)throws IOException {
            if(started)return;
            check(token);
            rate=sourceRate>=8000&&sourceRate<=48000?sourceRate:Wave.RATE;
            int code=callback.start(rate,AudioFormat.ENCODING_PCM_16BIT,1);
            if(code!=TextToSpeech.SUCCESS)throw new OutputClosed(code);
            started=true;firstAt=SystemClock.elapsedRealtime();
            record("output-start rate="+rate+" max="+callback.getMaxBufferSize()+" type="+callback.getClass().getSimpleName()+" paced="+paced);
        }
        void write(byte[] data,int n)throws IOException {
            check(token);
            if(paced){
                // Limit synthesized audio ahead of wall-clock playback to 180ms.
                // Android's queue also supplies backpressure; no busy wait.
                long target=firstAt+accepted*1000L/(2L*rate)-180;
                while(SystemClock.elapsedRealtime()<target){
                    check(token);
                    SystemClock.sleep(Math.min(10,Math.max(1,target-SystemClock.elapsedRealtime())));
                }
            }
            check(token);
            int code=callback.audioAvailable(data,0,n);
            if(code!=TextToSpeech.SUCCESS)throw new OutputClosed(code);
            accepted+=n;
        }
        int finish(){return callback.hasFinished()?TextToSpeech.SUCCESS:callback.done();}
    }
    private static final class StageFailure extends IOException { StageFailure(String stage){super(stage);} }
    private static String detail(Throwable e){
        if(e instanceof StageFailure || e instanceof Wave.Invalid)return e.getMessage();
        StackTraceElement[] s=e.getStackTrace();
        return e.getClass().getSimpleName()+(s.length==0?"":" at "+s[0].getClassName()+"."+s[0].getMethodName()+":"+s[0].getLineNumber());
    }
    private volatile String[] loaded={"eng","USA",""};
    private Detection detection;
    static volatile String lastExternal="لم يصل طلب قراءة خارجي منذ تشغيل الخدمة";
    static volatile String lastPreview="لم يصل طلب معاينة منذ تشغيل الخدمة";
    private boolean previewRequest;
    private String route;
    private void record(String stage) {
        if(previewRequest) lastPreview=stage; else lastExternal=stage;
        Diagnostics.note(this,(previewRequest?"preview ":"external ")+stage);
    }
    @Override public void onCreate(){ super.onCreate(); Diagnostics.init(this); detection=new Detection(this); }
    @Override protected String[] onGetLanguage(){ return loaded.clone(); }
    @Override protected int onIsLanguageAvailable(String l,String c,String v){
        if(l==null || l.isEmpty() || Engines.list(this).isEmpty()) return TextToSpeech.LANG_NOT_SUPPORTED;
        return TextToSpeech.LANG_AVAILABLE;
    }
    @Override protected int onLoadLanguage(String l,String c,String v){
        int status=onIsLanguageAvailable(l,c,v);
        if(status>=0) loaded=new String[]{l,c==null?"":c,v==null?"":v};
        return status;
    }
    private static void safeStop(TextToSpeech t){if(t!=null)try{t.stop();}catch(RuntimeException ignored){}}
    private static void safeShutdown(TextToSpeech t){if(t!=null)try{t.shutdown();}catch(RuntimeException ignored){}}
    @Override protected void onStop(){
        synchronized(activeLock){
            generation.cancel();
            safeStop(active);
            active=null;
        }
        lastStopElapsed=SystemClock.elapsedRealtime();
        Diagnostics.note(this,"stop requested id="+currentRequest+" callerUid="+currentCaller+" elapsedMs="+(lastStopElapsed-requestStarted)+" token="+generation.token());
    }
    @Override public void onDestroy(){
        onStop();
        for(TextToSpeech t:clients.values()) safeShutdown(t);
        clients.clear(); super.onDestroy();
    }
    private void check(int token) throws IOException { generation.check(token); }
    private void waitFor(CountDownLatch latch,int token,long timeout) throws Exception {
        long deadline=SystemClock.elapsedRealtime()+timeout;
        do {
            check(token);
            if(latch.await(20,TimeUnit.MILLISECONDS)) {check(token);return;}
        }while(SystemClock.elapsedRealtime()<deadline);
        throw new IOException("Connection timeout");
    }
    private TextToSpeech connect(String pkg,int token) throws Exception {
        check(token);
        TextToSpeech t=clients.get(pkg);
        if(t!=null)return t;
        CountDownLatch done=new CountDownLatch(1);
        AtomicInteger status=new AtomicInteger(TextToSpeech.ERROR);
        t=new TextToSpeech(this,s->{status.set(s);done.countDown();},pkg);
        try {
            waitFor(done,token,4000);
            if(status.get()!=TextToSpeech.SUCCESS) throw new IOException("Requested engine unavailable");
            check(token);clients.put(pkg,t);return t;
        }catch(Exception e){safeShutdown(t);throw e;}
    }
    private void discard(TextToSpeech t){
        if(t==null)return;
        for(Map.Entry<String,TextToSpeech> e:clients.entrySet())
            if(e.getValue()==t) clients.remove(e.getKey(),t);
        voiceConfig.remove(t);
        safeShutdown(t);
    }
    private TextToSpeech select(Locale locale,Map<String,String> engines,int token) throws Exception {
        String chosen=getSharedPreferences("routes",0).getString(locale.getLanguage(),"");
        route=locale.toLanguageTag();
        for(String pkg:EngineOrder.candidates(chosen,engines.keySet())){
            check(token);
            TextToSpeech t=null;
            try{
                t=connect(pkg,token);
                String voice=getSharedPreferences("voices",0).getString(Voices.key(locale.getLanguage(),pkg),"");
                String config=locale.toLanguageTag()+"/"+voice;
                if(config.equals(voiceConfig.get(t)) || Voices.apply(t,locale,voice)){
                    voiceConfig.put(t,config);
                    check(token);
                    route=locale.toLanguageTag()+" "+pkg;
                    record("selected "+route);
                    return t;
                }
                record("voice unavailable "+locale.toLanguageTag()+" "+pkg);
            }catch(InterruptedIOException cancel){throw cancel;}
            catch(Exception e){record("selection failure "+pkg+" "+detail(e));discard(t);}
        }
        throw new IOException("Requested language voice unavailable");
    }
    private void render(TextToSpeech t,String text,File file,int token,Output output,AtomicBoolean emitted) throws Exception {
        // Complete and validate a bounded file before forwarding it. Avoid
        // overflowing the Binder audio queue when playback applies backpressure.
        CountDownLatch done=new CountDownLatch(1);
        String id=UUID.randomUUID().toString();
        AtomicInteger result=new AtomicInteger(Integer.MIN_VALUE);
        AtomicInteger sampleRate=new AtomicInteger();
        AtomicLong bytes=new AtomicLong();
        UtteranceProgressListener listener=new UtteranceProgressListener(){
            public void onStart(String key){}
            public void onBeginSynthesis(String key,int rate,int encoding,int channels){
                if(id.equals(key))sampleRate.set(rate);
            }
            public void onAudioAvailable(String key,byte[] audio){
                if(id.equals(key)&&audio!=null)bytes.addAndGet(audio.length);
            }
            private void complete(String key,int status){
                if(id.equals(key)&&result.compareAndSet(Integer.MIN_VALUE,status))done.countDown();
            }
            public void onDone(String key){complete(key,TextToSpeech.SUCCESS);}
            public void onError(String key){complete(key,TextToSpeech.ERROR);}
            public void onError(String key,int code){complete(key,code);}
            public void onStop(String key,boolean interrupted){complete(key,-2);}
        };
        boolean completed=false;
        try{
            synchronized(activeLock){
                check(token);
                if(t.setOnUtteranceProgressListener(listener)!=TextToSpeech.SUCCESS)
                    throw new StageFailure("listener-rejected");
                active=t;
                int code=t.synthesizeToFile(text,new Bundle(),file,id);
                if(code!=TextToSpeech.SUCCESS)throw new StageFailure("file-request-code="+code);
            }
            long deadline=SystemClock.elapsedRealtime()+18000;
            while(!done.await(15,TimeUnit.MILLISECONDS)){
                check(token);
                if(SystemClock.elapsedRealtime()>deadline)throw new StageFailure("file-synthesis-timeout");
            }
            check(token);
            if(result.get()!=TextToSpeech.SUCCESS)throw new StageFailure("engine-result="+result.get());
            Wave.Info info=null;
            for(int attempt=0;attempt<12;attempt++){
                check(token);
                try{info=Wave.inspect(file);break;}
                catch(Wave.Invalid|EOFException incomplete){
                    if(attempt==11)throw incomplete;
                    Thread.sleep(15);
                }
            }
            if(info==null)throw new StageFailure("missing-wav");
            record("wav-ready "+route+" rate="+info.rate+" bytes="+info.length+" callbacks="+bytes.get()+" sourceRate="+sampleRate.get());
            check(token);
            // The upstream engine is healthy once its completed WAV is validated.
            // Do not stop/reconnect it merely because downstream playback closed.
            completed=true;
            synchronized(activeLock){if(active==t)active=null;}
            output.begin(info.rate);
            int chunk=Math.min(2048,output.callback.getMaxBufferSize())&~1;
            if(chunk<2)throw new StageFailure("invalid-output-buffer");
            Wave.convert(file,chunk,output.rate,(buf,n)->{
                if(n<=0)return;
                output.write(buf,n);
                emitted.set(true);
            });
            if(!emitted.get())throw new StageFailure("empty-converted-audio");
        }finally{
            synchronized(activeLock){
                if(active==t){
                    active=null;
                    if(!completed)safeStop(t);
                }
                try{t.setOnUtteranceProgressListener(null);}catch(RuntimeException ignored){}
            }
        }
    }
    @Override protected void onSynthesizeText(SynthesisRequest req,SynthesisCallback callback){
        final int token=generation.token();
        previewRequest=req.getCallerUid()==android.os.Process.myUid();
        route="request";
        currentRequest=requestIds.incrementAndGet();currentCaller=req.getCallerUid();requestStarted=SystemClock.elapsedRealtime();
        Output output=new Output(callback,token);
        record("request "+token+" id="+currentRequest+" callerUid="+currentCaller+" chars="+req.getCharSequenceText().length());
        try{
            check(token);
            String hint=Engines.locale(req.getLanguage(),req.getCountry(),req.getVariant()).toLanguageTag();
            Map<String,String> engines=Engines.list(this);
            if(engines.isEmpty())throw new IOException("No installed engine");

            for(Router.Part part:detection.route(req.getCharSequenceText(),hint)){
                check(token);
                if(part.text.trim().isEmpty())continue;
                for(String segment:Segments.split(part.text,Math.min(240,TextToSpeech.getMaxSpeechInputLength()))){
                    check(token);
                    if(segment.trim().isEmpty())continue;
                    boolean spoken=false;
                    for(int attempt=0;attempt<2&&!spoken;attempt++){
                        check(token);
                        TextToSpeech t=null;
                        AtomicBoolean emitted=new AtomicBoolean();
                        File file=null;
                        try{
                            t=select(Locale.forLanguageTag(part.lang),engines,token);
                            t.setPitch(Math.max(.01f,req.getPitch()/100f));
                            t.setSpeechRate(Math.max(.01f,req.getSpeechRate()/100f));
                            file=File.createTempFile("speech",".wav",getCacheDir());
                            render(t,segment,file,token,output,emitted);
                            spoken=true;
                        }catch(OutputClosed closed){throw closed;}
                        catch(InterruptedIOException cancel){throw cancel;}
                        catch(Exception failure){
                            check(token);
                            record("segment failure "+route+" "+detail(failure)+" emitted="+emitted.get()+" attempt="+(attempt+1));
                            discard(t);
                            if(emitted.get()||attempt==1)throw failure;
                        }finally{if(file!=null)file.delete();}
                    }
                }
            }
            check(token);
            if(!output.started)output.begin(Wave.RATE);
            int code=output.finish();
            record("done "+token+" id="+currentRequest+" code="+code+" bytes="+output.accepted);
        }catch(OutputClosed closed){
            // AOSP may return ERROR for a stopped callback before onStop arrives.
            // A closed callback cannot be reopened or replayed. Avoid raising a
            // second synthesis error and provoking further stop/retry cycles.
            long rejectedAt=SystemClock.elapsedRealtime();
            for(int i=0;i<5&&generation.token()==token;i++)SystemClock.sleep(4);
            boolean cancelled=generation.token()!=token||closed.code==-2;
            record("output-closed id="+currentRequest+" code="+closed.code+" accepted="+output.accepted+" rate="+output.rate+" cancelled="+cancelled+" sinceStartMs="+(rejectedAt-requestStarted));
        }catch(InterruptedIOException cancelled){
            record("cancelled "+token+" id="+currentRequest+" bytes="+output.accepted);
        }catch(Exception|LinkageError failure){
            if(generation.token()==token){
                record("failed "+route+" "+detail(failure));
                try{if(!callback.hasFinished())callback.error(TextToSpeech.ERROR_SYNTHESIS);}catch(RuntimeException ignored){}
            }
        }finally{
            try{if(!callback.hasFinished())output.finish();}catch(RuntimeException ignored){}
        }
    }
}