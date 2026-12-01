package ch.chhex.blickwinkel.category;

import java.util.List;

/** Was ein Kategorisierer von einer Story sieht: einige Titel aus verschiedenen Quellen. */
public record StoryText(long storyId, List<String> titles) {

    public StoryText {
        titles = List.copyOf(titles);
    }
}
