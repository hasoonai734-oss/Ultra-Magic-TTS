package app.futuremagic.tts;

import android.content.Context;
import android.icu.util.ULocale;
import android.text.Spanned;
import android.text.style.LocaleSpan;
import android.view.textclassifier.*;
import java.util.*;

final class Detection {
    final TextClassifier classifier;
    final android.util.LruCache<String,String> cache = new android.util.LruCache<>(256);
    Detection(Context c) { TextClassificationManager manager = c.getSystemService(TextClassificationManager.class); classifier = manager == null ? TextClassifier.NO_OP : manager.getTextClassifier(); }
    List<Router.Part> route(CharSequence text, String hint) {
        List<Router.Part> out = new ArrayList<>();
        for (int i = 0; i < text.length();) {
            int end = text.length();
            String tag = null;
            if (text instanceof Spanned) {
                Spanned s = (Spanned) text;
                end = s.nextSpanTransition(i,end,LocaleSpan.class);
                LocaleSpan[] spans = s.getSpans(i,end,LocaleSpan.class);
                if (spans.length > 0 && !spans[0].getLocales().isEmpty())
                    tag = spans[0].getLocales().get(0).toLanguageTag();
            }
            String slice = text.subSequence(i,end).toString();
            String tagged = tag == null || tag.equals("und") ? null : tag;
            out.addAll(Router.split(slice,tagged==null ? hint : tagged,(words,script,fallback)->
                tagged!=null && matches(tagged,script) ? tagged : guess(words,script,fallback,hint)));
            i = end;
        }
        return out;
    }
    boolean matches(String tag, Character.UnicodeScript script) {
        String iso = ULocale.addLikelySubtags(ULocale.forLanguageTag(tag)).getScript();
        if (iso.equals("Hans") || iso.equals("Hant")) return script == Character.UnicodeScript.HAN;
        if (iso.equals("Jpan")) return script == Character.UnicodeScript.HAN || script == Character.UnicodeScript.HIRAGANA || script == Character.UnicodeScript.KATAKANA;
        if (iso.equals("Kore")) return script == Character.UnicodeScript.HANGUL;
        try { return Character.UnicodeScript.forName(iso) == script; }
        catch (IllegalArgumentException e) { return false; }
    }
    String guess(String text, Character.UnicodeScript script, String fallback, String hint) {
        String key = hint + "\n" + text;
        String cached = cache.get(key);
        if (cached != null) return cached;
        String result = matches(hint,script) ? hint : fallback;
        if (classifier != null && text.trim().codePointCount(0,text.trim().length()) >= 4) try {
            TextLanguage found = classifier.detectLanguage(new TextLanguage.Request.Builder(text).build());
            if (found.getLocaleHypothesisCount() > 0) {
                ULocale best = found.getLocale(0);
                if (found.getConfidenceScore(best) >= 0.80f && matches(best.toLanguageTag(),script)) result = best.toLanguageTag();
            }
        } catch (RuntimeException ignored) { }
        cache.put(key,result);
        return result;
    }
}
