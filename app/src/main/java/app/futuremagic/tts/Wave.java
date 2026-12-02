package app.futuremagic.tts;

import java.io.*;
import java.nio.charset.StandardCharsets;

final class Wave {
    static final int RATE = 24000;
    interface Sink { void write(byte[] data,int size) throws IOException; }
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
    static void convert(File file,int max,Sink sink) throws IOException {
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            if(!tag(in).equals("RIFF")) throw new IOException("RIFF");
            number(in,4);
            if(!tag(in).equals("WAVE")) throw new IOException("WAVE");
            int format=0,channels=0,rate=0,bits=0;
            while(true) {
                String id=tag(in);
                long n=Integer.toUnsignedLong(number(in,4));
                if(id.equals("fmt ") && n>=16) {
                    format=number(in,2); channels=number(in,2); rate=number(in,4);
                    number(in,4); number(in,2); bits=number(in,2); n-=16;
                } else if(id.equals("data")) {
                    if(channels<1 || channels>8 || rate<1000 || rate>384000 ||
                        !(format==1 && (bits==8 || bits==16) || format==3 && bits==32))
                        throw new IOException("Unsupported PCM format");
                    byte[] buf=new byte[max & ~1]; int used=0,phase=0,prev=0;
                    if(buf.length<2) throw new IOException("Buffer too small");
                    int frame=channels*bits/8;
                    for(long pos=0;pos+frame<=n;pos+=frame) {
                        int sum=0;
                        for(int c=0;c<channels;c++) {
                            int raw=number(in,bits/8);
                            sum+=bits==8 ? (raw-128)*256 : bits==16 ? (short)raw :
                                Math.round(Math.max(-1f,Math.min(1f,Float.intBitsToFloat(raw)))*32767);
                        }
                        int sample=sum/channels;
                        if(pos==0) prev=sample;
                        phase+=RATE;
                        while(phase>=rate) {
                            phase-=rate;
                            int output=sample-(sample-prev)*phase/RATE;
                            buf[used++]=(byte)output; buf[used++]=(byte)(output>>8);
                            if(used==buf.length) { sink.write(buf,used); used=0; }
                        }
                        prev=sample;
                    }
                    if(used>0) sink.write(buf,used);
                    return;
                }
                skip(in,n+(n & 1));
            }
        }
    }
}
