package app.futuremagic.tts;
import java.util.*;
final class Segments {
    static List<String> split(String text,int max){
        if(max<2)throw new IllegalArgumentException("max");
        List<String> result=new ArrayList<>();
        for(int start=0;start<text.length();){
            int end=Math.min(start+max,text.length());
            if(end<text.length()){
                if(Character.isHighSurrogate(text.charAt(end-1)))end--;
                int floor=start+Math.max(1,max/3),cut=-1;
                for(int i=end-1;i>=floor;i--){
                    char c=text.charAt(i);
                    if(c=='.'||c=='!'||c=='?'||c=='؟'||c=='؛'||c=='\n'){cut=i+1;break;}
                }
                if(cut<0)for(int i=end-1;i>=floor;i--)if(Character.isWhitespace(text.charAt(i))){cut=i+1;break;}
                if(cut>start)end=cut;
            }
            result.add(text.substring(start,end));
            start=end;
        }
        return result;
    }
}