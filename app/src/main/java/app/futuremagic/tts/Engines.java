package app.futuremagic.tts;

import android.content.*;
import android.content.pm.*;
import android.speech.tts.TextToSpeech;
import java.util.*;

final class Engines {
    static Map<String,String> list(Context c) {
        Map<String,String> result=new LinkedHashMap<>();
        PackageManager pm=c.getPackageManager();
        for(ResolveInfo info:pm.queryIntentServices(new Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE),0)) {
            String pkg=info.serviceInfo.packageName;
            if(!pkg.equals(c.getPackageName()) && !pkg.equals("app.futuremagic.tts") && !pkg.startsWith("app.futuremagic.tts.")) result.put(pkg,info.loadLabel(pm).toString());
        }
        return result;
    }
    static Locale locale(String language,String country,String variant) {
        for(Locale l:Locale.getAvailableLocales()) try {
            if((l.getLanguage().equals(language)||l.getISO3Language().equals(language)) &&
               (country==null||country.isEmpty()||l.getCountry().equals(country)||l.getISO3Country().equals(country)))
                return new Locale(l.getLanguage(),country==null||country.isEmpty()?"":l.getCountry(),variant==null?"":variant);
        } catch(MissingResourceException ignored) {}
        return Locale.forLanguageTag(language==null?"und":language);
    }
}
