package app.futuremagic.tts;
import android.content.Context;
import android.util.Log;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
final class Diagnostics {
    private static final AtomicBoolean installed = new AtomicBoolean();
    private static final ThreadPoolExecutor writer = new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<Runnable>(256),new ThreadPoolExecutor.DiscardOldestPolicy());
    private static File file(Context c) { return new File(c.getFilesDir(),"speech-diagnostics.log"); }
    static void init(Context c) {
        if (!installed.compareAndSet(false,true)) return;
        final Context app=c.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous=Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread,error)->{
            append(app,"FATAL "+error.getClass().getName());
            if(previous!=null) previous.uncaughtException(thread,error);
        });
        note(app,"process start");
    }
    static void note(Context c,String stage) {
        final Context app=c.getApplicationContext();
        final String msg=System.currentTimeMillis()+" "+stage.replace('\n',' ').replace('\r',' ');
        Log.d("FutureMagicTTS",stage);
        writer.execute(()->append(app,msg));
    }
    private static synchronized void append(Context c,String line) {
        try {
            File f=file(c);
            if(f.length()>96000){
                byte[] old=Files.readAllBytes(f.toPath());
                try(FileOutputStream out=new FileOutputStream(f)){out.write(old,old.length-48000,48000);}
            }
            try(FileOutputStream out=new FileOutputStream(f,true)){
                out.write((line+"\n").getBytes(StandardCharsets.UTF_8));
            }
        }catch(IOException|RuntimeException ignored){}
    }
    static synchronized String read(Context c) {
        try { return new String(Files.readAllBytes(file(c).toPath()),StandardCharsets.UTF_8); }
        catch(IOException e){return "لا يوجد سجل بعد";}
    }
}