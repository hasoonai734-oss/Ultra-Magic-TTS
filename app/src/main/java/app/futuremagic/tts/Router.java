package app.futuremagic.tts;

import java.util.*;

final class Router {
    interface Guess { String language(String text, Character.UnicodeScript script, String fallback); }
    static final class Part {
        final String text, lang;
        Part(String text, String lang) { this.text = text; this.lang = lang; }
    }
    static List<Part> split(String text, String hint, Guess guess) {
        List<Part> out = new ArrayList<>();
        Character.UnicodeScript current = null;
        int start = 0;
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i);
            Character.UnicodeScript s = Character.UnicodeScript.of(cp);
            if (Character.isLetter(cp) && s != Character.UnicodeScript.COMMON && s != Character.UnicodeScript.INHERITED) {
                if (current != null && s != current) {
                    add(out, text.substring(start, i), hint, current, guess);
                    start = i;
                }
                current = s;
            }
            i += Character.charCount(cp);
        }
        if (start < text.length()) add(out, text.substring(start), hint, current, guess);
        return out;
    }
    static void add(List<Part> out, String text, String hint, Character.UnicodeScript s, Guess guess) {
        String fallback = hint;
        if (s != null) switch (s) {
            case ARABIC: out.add(new Part(text, "ar")); return;
            case LATIN: out.add(new Part(text, "en")); return;
            case HAN: out.add(new Part(text, "zh")); return;
            case KATAKANA: case HIRAGANA: fallback = "ja"; break;
            case HANGUL: fallback = "ko"; break;
            case CYRILLIC: fallback = "ru"; break;
            case GREEK: fallback = "el"; break;
            case HEBREW: fallback = "he"; break;
            case THAI: fallback = "th"; break;
            case DEVANAGARI: fallback = "hi"; break;
            default: break;
        }
        String lang = s == null ? hint : guess.language(text, s, fallback);
        out.add(new Part(text,lang));
    }
}
