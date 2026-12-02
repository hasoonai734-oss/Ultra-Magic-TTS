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
        Diagnostics.note(this,"stop requested");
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
                if(Voices.apply(t,locale,voice)){
                    check(token);
                    route=locale.toLanguageTag()+" "+pkg;
                    record("selected "+route);
                    return t;
                }
                record("voice unavailable "+locale.toLanguageTag()+" "+pkg);
            }catch(InterruptedIOException cancel){throw cancel;}
            catch(Exception e){record("selection failure "+pkg+" "+e.getClass().getSimpleName());discard(t);}
        }
        throw new IOException("Requested language voice unavailable");
    }
    private void render(TextToSpeech t,String text,File file,int token,SynthesisCallback callback,AtomicBoolean emitted) throws Exception {
        ArrayBlockingQueue<byte[]> chunks=new ArrayBlockingQueue<>(128);
        CountDownLatch done=new CountDownLatch(1);
        String id=UUID.randomUUID().toString();
        AtomicBoolean closed=new AtomicBoolean(), success=new AtomicBoolean(), overflow=new AtomicBoolean();
        AtomicReference<int[]> format=new AtomicReference<>();
        UtteranceProgressListener listener=new UtteranceProgressListener(){
            public void onStart(String key){}
            public void onBeginSynthesis(String key,int rate,int encoding,int channels){
                if(id.equals(key)&&!closed.get()) format.set(new int[]{rate,encoding,channels});
            }
            public void onAudioAvailable(String key,byte[] audio){
                if(!id.equals(key)||closed.get()||generation.token()!=token||audio==null||audio.length==0||overflow.get())return;
                if(!chunks.offer(audio.clone()))overflow.set(true);
            }
            public void onDone(String key){if(id.equals(key)){success.set(true);done.countDown();}}
            public void onError(String key){if(id.equals(key))done.countDown();}
            public void onError(String key,int code){if(id.equals(key))done.countDown();}
            public void onStop(String key,boolean interrupted){if(id.equals(key))done.countDown();}
        };
        Wave.Sink sink=(buf,n)->{
            check(token);
            if(n<=0)return;
            if(callback.audioAvailable(buf,0,n)!=TextToSpeech.SUCCESS)throw new IOException("Reader rejected audio");
            emitted.set(true);
        };
        Pcm pcm=null;
        boolean useFile=false, completed=false;
        try{
            synchronized(activeLock){
                check(token);
                if(t.setOnUtteranceProgressListener(listener)!=TextToSpeech.SUCCESS)
                    throw new IOException("Listener rejected");
                active=t;
                if(t.synthesizeToFile(text,new Bundle(),file,id)!=TextToSpeech.SUCCESS)
                    throw new IOException("Synthesis refused");
            }
            long deadline=SystemClock.elapsedRealtime()+(text.length()>160?15000:6500);
            while(done.getCount()!=0 || !chunks.isEmpty()){
                check(token);
                byte[] audio=chunks.poll(15,TimeUnit.MILLISECONDS);
                if(overflow.get()){
                    if(emitted.get())throw new IOException("Audio queue overflow after streaming");
                    useFile=true; chunks.clear();
                }
                if(audio!=null){
                    int[] fmt=format.get();
                    if(pcm==null && fmt==null)useFile=true;
                    if(!useFile){
                        if(pcm==null)try{pcm=new Pcm(fmt[0],fmt[1],fmt[2],callback.getMaxBufferSize(),sink);}
                        catch(IOException|LinkageError invalid){useFile=true;}
                        if(!useFile)try{pcm.accept(audio);}
                        catch(LinkageError invalid){if(emitted.get())throw new IOException("Native audio failure",invalid);useFile=true;}
                    }
                    deadline=SystemClock.elapsedRealtime()+6500;
                }else if(SystemClock.elapsedRealtime()>deadline)throw new IOException("Synthesis stalled");
            }
            check(token);
            if(!success.get())throw new IOException("Synthesis failed or stopped");
            if(!useFile&&pcm!=null&&emitted.get())pcm.finish();
            else if(!emitted.get())Wave.convert(file,callback.getMaxBufferSize(),sink);
            if(!emitted.get())throw new IOException("Empty audio");
            completed=true;
        }finally{
            closed.set(true);chunks.clear();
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
        record("request "+token);
        try{
            check(token);
            String hint=Engines.locale(req.getLanguage(),req.getCountry(),req.getVariant()).toLanguageTag();
            Map<String,String> engines=Engines.list(this);
            if(engines.isEmpty())throw new IOException("No installed engine");
            if(callback.start(Wave.RATE,AudioFormat.ENCODING_PCM_16BIT,1)!=TextToSpeech.SUCCESS)throw new IOException("Reader rejected start");
            for(Router.Part part:detection.route(req.getCharSequenceText(),hint)){
                check(token);
                if(part.text.trim().isEmpty())continue;
                for(int i=0;i<part.text.length();){
                    int end=Math.min(i+TextToSpeech.getMaxSpeechInputLength(),part.text.length());
                    if(end<part.text.length()&&Character.isHighSurrogate(part.text.charAt(end-1)))end--;
                    String segment=part.text.substring(i,end);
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
                            render(t,segment,file,token,callback,emitted);
                            spoken=true;
                        }catch(InterruptedIOException cancel){throw cancel;}
                        catch(Exception failure){
                            check(token);
                            record("segment failure "+route+" "+failure.getClass().getSimpleName()+" attempt="+(attempt+1));
                            discard(t);
                            if(emitted.get()||attempt==1)throw failure;
                        }finally{if(file!=null)file.delete();}
                    }
                    i=end;
                }
            }
            check(token);callback.done();record("done "+token);
        }catch(InterruptedIOException cancelled){record("cancelled "+token);}
        catch(Exception|LinkageError failure){
            if(generation.token()==token){
                record("failed "+route+" "+failure.getClass().getSimpleName());
                try{callback.error(TextToSpeech.ERROR_SYNTHESIS);callback.done();}catch(RuntimeException ignored){}
            }
        }
    }
}