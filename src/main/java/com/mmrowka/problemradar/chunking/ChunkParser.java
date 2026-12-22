package com.mmrowka.problemradar.chunking;

import com.mmrowka.problemradar.chunking.model.Chunk;
import com.mmrowka.problemradar.chunking.model.ChunkType;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class ChunkParser {

    private final int wordLimit;
    private final int wordOverlapLimit;

    private static final Set<String> MODERATION_MARKERS = Set.of(
            "[ Removed by moderator ]",
            "[ Removed by Reddit ]",
            "[ Removed by Reddit on account of violating the [content policy](/help/contentpolicy). ]"
    );

    public ChunkParser() {
        this(350, 50);
    }

    public ChunkParser(int wordLimit, int wordOverlapLimit) {
        if (wordLimit < 1 || wordOverlapLimit < 0 || wordOverlapLimit >= wordLimit) {
            throw new IllegalArgumentException(
                    "Need wordLimit >= 1 and 0 <= wordOverlapLimit < wordLimit, got %d and %d"
                            .formatted(wordLimit, wordOverlapLimit));
        }
        this.wordLimit = wordLimit;
        this.wordOverlapLimit = wordOverlapLimit;
    }

    public List<Chunk> parse(String title, String body, List<String> orderedComments) {
        List<Chunk> result = new ArrayList<>();
        String cleanTitle = StringUtils.hasText(title) ? String.join(" ", words(title)) : "";
        cleanTitle = withoutMarker(cleanTitle);

        parsePost(result, cleanTitle, words(withoutMarker(body)));
        parseComments(result, cleanTitle, orderedComments == null ? List.of() : orderedComments);

        return result;
    }

    private void parsePost(List<Chunk> result, String title, List<String> body) {
        if (body.isEmpty()) {
            // a removed post still has its title
            if (!title.isEmpty()) {
                result.add(chunk(ChunkType.POST, 0, title, List.of()));
            }
            return;
        }

        int order = 0;
        int start = 0;
        while (true) {
            int end = Math.min(start + wordLimit, body.size());
            result.add(chunk(ChunkType.POST, order++, title, body.subList(start, end)));
            if (end == body.size()) {
                return;
            }
            start = end - wordOverlapLimit;
        }
    }

    private void parseComments(List<Chunk> result, String title, List<String> comments) {
        String wholeComment = "";
        for (String element : comments) {
            List<String> words = words(element);
            wholeComment = wholeComment + " " + String.join(" ", words);
        }

        int order = 0;
        List<String> words = words(wholeComment);
        for (int start = 0; start < words.size(); start += wordLimit) {
            int end = Math.min(start + wordLimit, words.size());
            result.add(chunk(ChunkType.COMMENTS, order++, title, words.subList(start, end)));
        }
    }

    private static Chunk chunk(ChunkType type, int order, String title, List<String> words) {
        List<String> parts = new ArrayList<>();
        if (!title.isEmpty()) {
            parts.add(title);
        }
        parts.addAll(words);

        return Chunk.builder()
                .id(UUID.randomUUID())
                .orderNumber(order)
                .chunkType(type)
                .chunk(String.join(" ", parts))
                .build();
    }

    private static List<String> words(String text) {
        if (!StringUtils.hasText(text)) {
            return List.of();
        }
        return List.of(text.trim().split("\\s+"));
    }

    private static String withoutMarker(String text) {
        return text != null && MODERATION_MARKERS.contains(text.strip()) ? "" : text;
    }

}
