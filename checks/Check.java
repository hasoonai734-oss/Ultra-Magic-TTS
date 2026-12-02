package app.futuremagic.tts;
import java.util.*;
import java.io.*;
public class Check {
    static void routing(String input,String... expected){
        List<Router.Part> parts=Router.split(input,"ar",(t,s,f)->f);
        if(parts.size()!=expected.length)throw new AssertionError(input);
        StringBuilder reconstructed=new StringBuilder();
        for(int i=0;i<expected.length;i++){
            if(!parts.get(i).lang.equals(expected[i]))throw new AssertionError(parts.get(i).lang);
            reconstructed.append(parts.get(i).text);
        }
        if(!input.contentEquals(reconstructed))throw new AssertionError();
    }
    public static void main(String[] args)throws Exception {
        routing("افتح Settings ثم اختر 中文","ar","en","ar","zh");
        routing("١٢٣!","ar"); routing("عَرَبِيّ","ar"); routing("🔊中文 Hello","zh","en"); routing("");
        byte[] header={82,73,70,70,40,0,0,0,87,65,86,69,102,109,116,32,16,0,0,0,1,0,1,0,(byte)192,93,0,0,(byte)128,(byte)187,0,0,2,0,16,0,100,97,116,97,4,0,0,0,1,0,2,0};
        File f=File.createTempFile("wave","wav");
        try {
            java.nio.file.Files.write(f.toPath(),header);
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            Wave.convert(f,2,(buf,n)->out.write(buf,0,n));
            if(!Arrays.equals(out.toByteArray(),new byte[]{1,0,2,0}))throw new AssertionError();
            out.reset(); Wave.convert(f,2,24000,(buf,n)->out.write(buf,0,n));
            if(!Arrays.equals(out.toByteArray(),new byte[]{1,0,2,0}))throw new AssertionError("Native rate passthrough");
            final int[] calls={0};
            try{Wave.convert(f,2,24000,(buf,n)->{if(++calls[0]==2)throw new IOException("closed output");});throw new AssertionError("Output rejection ignored");}catch(IOException expected){if(calls[0]!=2)throw new AssertionError();}
            header[24]=(byte)224; header[25]=46;
            java.nio.file.Files.write(f.toPath(),header); out.reset();
            Wave.convert(f,4,(buf,n)->out.write(buf,0,n));
            if(out.size()!=8)throw new AssertionError();
        } finally { f.delete(); }
        routing("تشغيل YouTube ثم 中文","ar","en","ar","zh");
        routing("تحميل APK","ar","en");
        String longText=String.join(" ",Collections.nCopies(400,"في هذه الجملة الطويلة نختبر استمرار القراءة."));
        List<String> blocks=Segments.split(longText,240);
        if(blocks.size()<10||!longText.equals(String.join("",blocks)))throw new AssertionError("Lost long text");
        for(String block:blocks)if(block.length()>240)throw new AssertionError("Oversize text");
        File broken=File.createTempFile("truncated",".wav");
        try{
            byte[] truncated={82,73,70,70,40,0,0,0,87,65,86,69,102,109,116,32,16,0,0,0,1,0,1,0,(byte)192,93,0,0,(byte)128,(byte)187,0,0,2,0,16,0,100,97,116,97,4,0,0,0,1};
            java.nio.file.Files.write(broken.toPath(),truncated);
            try{Wave.inspect(broken);throw new AssertionError("Accepted truncated WAV");}
            catch(Wave.Invalid expected){}
        }finally{broken.delete();}
        routing("تحميل APK 中文","ar","en","zh");
        for(int i=0;i<1000;i++){SpeechSession x=new SpeechSession();int t=x.token();x.cancel();try{x.check(t);throw new AssertionError("Old token survived");}catch(InterruptedIOException expected){}x.check(x.token());}
        String[] expectedLanguages = {"en", "ar", "en", "zh", "en"};
        List<Router.Part> strict = Router.split("G شو ماكس Jieshuo Max中文Ｇ", "zh",
            (text, script, fallback) -> { throw new AssertionError("Unexpected language guessing"); });
        if (strict.size() != expectedLanguages.length) throw new AssertionError();
        for (int i = 0; i < expectedLanguages.length; i++)
            if (!expectedLanguages[i].equals(strict.get(i).lang)) throw new AssertionError(strict.get(i).text);
        Set<String> installed=new LinkedHashSet<>(Arrays.asList("acapela","vocalizer"));
        if(!EngineOrder.candidates("vocalizer",installed).equals(Collections.singletonList("vocalizer")))throw new AssertionError();
        if(!EngineOrder.candidates("missing",installed).isEmpty())throw new AssertionError();
        if(EngineOrder.candidates("",installed).size()!=2)throw new AssertionError();
        List<Router.Part> mixed=Router.split("تشغيل YouTube 中文","zh",(t,script,fallback)->fallback);
        if(!mixed.get(0).lang.equals("ar") || !mixed.get(1).lang.equals("en") || !mixed.get(2).lang.equals("zh"))throw new AssertionError();
        SpeechSession session=new SpeechSession();
        int old=session.token();
        if (args.length == 1 && args[0].equals("routing")) {
            System.out.println("Routing, WAV fallback, engine preferences and label tests passed");
            return;
        }
        ByteArrayOutputStream live=new ByteArrayOutputStream();
        Pcm pcm=new Pcm(24000,2,1,8,(buf,n)->{session.check(old); live.write(buf,0,n);});
        pcm.accept(new byte[]{1}); pcm.accept(new byte[]{0,2,0});
        if(!Arrays.equals(live.toByteArray(),new byte[]{1,0,2,0}))throw new AssertionError();
        session.cancel();
        try { pcm.accept(new byte[]{3,0}); throw new AssertionError("Old audio played"); }
        catch(InterruptedIOException expected){}
        try { session.check(old); throw new AssertionError("Old language started"); }
        catch(InterruptedIOException expected){}
        session.check(session.token());
        System.out.println("Routing, label hints, WAV fallback, partial frames and interruption passed");
    }
}
