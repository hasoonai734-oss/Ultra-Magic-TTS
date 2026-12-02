package app.futuremagic.tts;

import java.io.*;
import java.nio.charset.StandardCharsets;

final class Wave {
    static final int RATE = 24000;
    interface Sink { void write(byte[] data,int size) throws IOException; }
    static final class Invalid extends IOException { Invalid(String reason){super(reason);} }
    static final class Info {
        final int rate,channels,bits,format;
        final long offset,length;
        Info(int rate,int channels,int bits,int format,long offset,long length){
            this.rate=rate;this.channels=channels;this.bits=bits;this.format=format;this.offset=offset;this.length=length;
        }
    }
    static Info inspect(File file)throws IOException{
        try(RandomAccessFile in=new RandomAccessFile(file,"r")){
            if(in.length()<44)throw new Invalid("wav-header-incomplete");
            if(in.readInt()!=0x52494646)throw new Invalid("wav-not-riff");
            in.readInt();
            if(in.readInt()!=0x57415645)throw new Invalid("wav-not-wave");
            int rate=0,channels=0,bits=0,format=0;
            while(in.getFilePointer()+8<=in.length()){
                int id=in.readInt();
                long n=Integer.toUnsignedLong(Integer.reverseBytes(in.readInt()));
                long pos=in.getFilePointer();
                if(id==0x666d7420&&n>=16&&pos+16<=in.length()){
                    format=Short.toUnsignedInt(Short.reverseBytes(in.readShort()));
                    channels=Short.toUnsignedInt(Short.reverseBytes(in.readShort()));
                    rate=Integer.reverseBytes(in.readInt());in.skipBytes(6);
                    bits=Short.toUnsignedInt(Short.reverseBytes(in.readShort()));
                    if(format==65534&&n>=40&&pos+40<=in.length()){
                        in.seek(pos+24);format=Integer.reverseBytes(in.readInt());
                    }
                }else if(id==0x64617461){
                    if(channels<1||channels>8||rate<1000||rate>384000||
                        !(format==1&&(bits==8||bits==16||bits==24||bits==32)||format==3&&bits==32))
                        throw new Invalid("wav-format="+format+" bits="+bits+" rate="+rate+" channels="+channels);
                    if(n==0||n>in.length()-pos)throw new Invalid("wav-incomplete declared="+n+" available="+(in.length()-pos));
                    int frame=channels*bits/8;
                    if(n%frame!=0)throw new Invalid("wav-frame-incomplete");
                    return new Info(rate,channels,bits,format,pos,n);
                }
                if(n>in.length()-pos)throw new Invalid("wav-chunk-incomplete");
                in.seek(pos+n+(n&1));
            }
            throw new Invalid("wav-data-missing");
        }
    }
    static int number(DataInputStream in,int bytes) throws IOException {
        int v=0;
        for(int i=0;i<bytes;i++) v |= in.readUnsignedByte() << (8*i);
        return v;
    }
    static String tag(DataInputStream in) throws IOException {
        byte[] b=new byte[4]; in.readFully(b); return new String(b,StandardCharsets.US_ASCII);
    }
    static void skip(DataInputStream in,long size) throws IOException {
        while(size>0) {
            long n=in.skip(size);
            if(n==0) { in.readUnsignedByte(); n=1; }
            size-=n;
        }
    }
    static void convert(File file,int max,Sink sink)throws IOException{convert(file,max,RATE,sink);}
    static void convert(File file,int max,int targetRate,Sink sink)throws IOException{
        if(targetRate<1000||targetRate>384000)throw new Invalid("target-rate-invalid");
        Info info=inspect(file);
        if(info.rate==targetRate&&info.channels==1&&info.bits==16&&info.format==1){
            try(RandomAccessFile in=new RandomAccessFile(file,"r")){
                in.seek(info.offset);
                byte[] buf=new byte[max&~1];
                if(buf.length<2)throw new Invalid("wav-buffer-too-small");
                for(long remaining=info.length;remaining>0;){
                    int n=(int)Math.min(remaining,buf.length);
                    in.readFully(buf,0,n);sink.write(buf,n);remaining-=n;
                }
            }
            return;
        }
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
            skip(in,info.offset);
            int rate=info.rate,channels=info.channels,bits=info.bits,format=info.format;
            byte[] buf=new byte[max & ~1];int used=0,phase=0,prev=0;
            if(buf.length<2)throw new Invalid("wav-buffer-too-small");
            int frame=channels*bits/8;
            for(long pos=0;pos+frame<=info.length;pos+=frame){
                int sum=0;
                for(int c=0;c<channels;c++){
                    int raw=number(in,bits/8);
                    int sample;
                    if(format==3)sample=Math.round(Math.max(-1f,Math.min(1f,Float.intBitsToFloat(raw)))*32767);
                    else if(bits==8)sample=(raw-128)*256;
                    else if(bits==16)sample=(short)raw;
                    else if(bits==24)sample=(raw<<8)>>16;
                    else sample=raw>>16;
                    sum+=sample;
                }
                int sample=sum/channels;
                if(pos==0)prev=sample;
                phase+=targetRate;
                while(phase>=rate){
                    phase-=rate;
                    int output=sample-(sample-prev)*phase/targetRate;
                    buf[used++]=(byte)output;buf[used++]=(byte)(output>>8);
                    if(used==buf.length){sink.write(buf,used);used=0;}
                }
                prev=sample;
            }
            if(used>0)sink.write(buf,used);
        }
    }
}
