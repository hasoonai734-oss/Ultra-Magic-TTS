package app.futuremagic.tts;

import java.util.*;
final class EngineOrder {
    static Collection<String> candidates(String chosen,Set<String> installed){
        if(chosen.isEmpty()) return installed;
        return installed.contains(chosen) ? Collections.singletonList(chosen) : Collections.emptyList();
    }
}
