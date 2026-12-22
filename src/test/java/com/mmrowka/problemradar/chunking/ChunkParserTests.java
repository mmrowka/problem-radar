package com.mmrowka.problemradar.chunking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.mmrowka.problemradar.chunking.model.Chunk;
import com.mmrowka.problemradar.chunking.model.ChunkType;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

class ChunkParserTests {

    private static final String TITLE = "Title";

    @Nested
    class EmptyAndNullInput {

        private final ChunkParser chunkParser = new ChunkParser(3, 1);

        @Test
        void nullBodyGivesOnlyTheTitle() {
            // body is NULL in the database for removed and deleted posts
            assertThatCode(() -> chunkParser.parse(TITLE, null, List.of())).doesNotThrowAnyException();
            assertThat(texts(chunkParser.parse(TITLE, null, List.of()), ChunkType.POST)).containsExactly(TITLE);
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "   ", "\n\t"})
        void emptyBodyGivesOnlyTheTitle(String body) {
            assertThat(texts(chunkParser.parse(TITLE, body, List.of()), ChunkType.POST)).containsExactly(TITLE);
        }

        @Test
        void nullTitleIsLeftOut() {
            // title is nullable in the database
            assertThatCode(() -> chunkParser.parse(null, "a b", List.of())).doesNotThrowAnyException();
            assertThat(texts(chunkParser.parse(null, "a b", List.of()), ChunkType.POST)).containsExactly("a b");
        }

        @Test
        void emptyTitleIsLeftOut() {
            assertThat(texts(chunkParser.parse("", "a b", List.of()), ChunkType.POST)).containsExactly("a b");
        }

        @Test
        void nullCommentListMeansNoComments() {
            assertThatCode(() -> chunkParser.parse(TITLE, "a", null)).doesNotThrowAnyException();
            assertThat(texts(chunkParser.parse(TITLE, "a", null), ChunkType.COMMENTS)).isEmpty();
        }

        @Test
        void emptyCommentListMeansNoComments() {
            assertThat(texts(chunkParser.parse(TITLE, "a", List.of()), ChunkType.COMMENTS)).isEmpty();
        }

        @Test
        void skipsNullComments() {
            List<Chunk> chunks = chunkParser.parse(TITLE, "a", Arrays.asList("x", null, "y"));

            assertThat(texts(chunks, ChunkType.COMMENTS)).containsExactly("Title x y");
        }

        @Test
        void skipsEmptyComments() {
            List<Chunk> chunks = chunkParser.parse(TITLE, "a", List.of("x", ""));

            assertThat(texts(chunks, ChunkType.COMMENTS)).containsExactly("Title x");
        }

        @Test
        void skipsBlankComments() {
            List<Chunk> chunks = chunkParser.parse(TITLE, "a", List.of("x", "   ", "\n"));

            assertThat(texts(chunks, ChunkType.COMMENTS)).containsExactly("Title x");
        }

        @Test
        void collapsesWhitespace() {
            List<Chunk> chunks = chunkParser.parse(TITLE, "  a \n\t b  ", List.of(" x\n\ny "));

            assertThat(texts(chunks, ChunkType.POST)).containsExactly("Title a b");
            assertThat(texts(chunks, ChunkType.COMMENTS)).containsExactly("Title x y");
        }
    }

    @Nested
    class ModerationMarkers {

        private final ChunkParser chunkParser = new ChunkParser(3, 1);

        @ParameterizedTest
        @ValueSource(strings = {
                "[ Removed by moderator ]",
                "[ Removed by Reddit ]",
                "[ Removed by Reddit on account of violating the [content policy](/help/contentpolicy). ]"
        })
        void bodyThatIsOnlyAMarkerGivesOnlyTheTitle(String marker) {
            assertThat(texts(chunkParser.parse(TITLE, marker, List.of()), ChunkType.POST)).containsExactly(TITLE);
        }

        @Test
        void markerSurroundedByWhitespaceIsDropped() {
            List<Chunk> chunks = chunkParser.parse(TITLE, "  \n[ Removed by moderator ]\t ", List.of());

            assertThat(texts(chunks, ChunkType.POST)).containsExactly(TITLE);
        }

        @Test
        void titleThatIsOnlyAMarkerIsLeftOut() {
            List<Chunk> chunks = chunkParser.parse("[ Removed by moderator ]", "a b", List.of("x"));

            assertThat(texts(chunks, ChunkType.POST)).containsExactly("a b");
            assertThat(texts(chunks, ChunkType.COMMENTS)).containsExactly("x");
        }

        @ParameterizedTest
        @NullAndEmptySource
        void titleThatIsOnlyAMarkerWithoutBodyGivesNoChunks(String body) {
            // the most common case: a removed post with no body and no comments
            assertThat(chunkParser.parse("[ Removed by moderator ]", body, List.of())).isEmpty();
        }

        @Test
        void titleAndBodyBothMarkersGiveNoPostChunk() {
            List<Chunk> chunks = chunkParser.parse("[ Removed by Reddit ]", "[ Removed by Reddit ]", List.of());

            assertThat(chunks).isEmpty();
        }

        @Test
        void markerInsideLongerTextIsKept() {
            List<Chunk> chunks = new ChunkParser().parse(TITLE, "edit: [ Removed by moderator ]", List.of());

            assertThat(texts(chunks, ChunkType.POST)).containsExactly("Title edit: [ Removed by moderator ]");
        }

        @Test
        void markerMatchIsCaseSensitive() {
            List<Chunk> chunks = new ChunkParser().parse(TITLE, "[ removed by moderator ]", List.of());

            assertThat(texts(chunks, ChunkType.POST)).containsExactly("Title [ removed by moderator ]");
        }
    }

    @Nested
    class PostSizes {

        private final ChunkParser chunkParser = new ChunkParser(3, 1);

        @Test
        void oneWord() {
            assertThat(posts("A")).containsExactly("Title A");
        }

        @Test
        void exactlyTheLimit() {
            assertThat(posts("A B C")).containsExactly("Title A B C");
        }

        @Test
        void oneWordOverTheLimit() {
            assertThat(posts("A B C D")).containsExactly("Title A B C", "Title C D");
        }

        @Test
        void sixWords() {
            assertThat(posts("A B C D E F")).containsExactly("Title A B C", "Title C D E", "Title E F");
        }

        @Test
        void sevenWords() {
            assertThat(posts("A B C D E F G")).containsExactly("Title A B C", "Title C D E", "Title E F G");
        }

        @Test
        void nineWords() {
            assertThat(posts("A B C D E F G H I"))
                    .containsExactly("Title A B C", "Title C D E", "Title E F G", "Title G H I");
        }

        @Test
        void numbersPostChunksFromZero() {
            List<Chunk> chunks = chunkParser.parse(TITLE, "A B C D E F G", List.of());

            assertThat(chunks).extracting(Chunk::orderNumber).containsExactly(0, 1, 2);
            assertThat(chunks).extracting(Chunk::chunkType).containsOnly(ChunkType.POST);
        }

        private List<String> posts(String body) {
            return texts(chunkParser.parse(TITLE, body, List.of()), ChunkType.POST);
        }
    }

    @Nested
    class CommentSizes {

        private final ChunkParser chunkParser = new ChunkParser(3, 1);

        @Test
        void shortCommentsShareAChunk() {
            List<Chunk> chunks = chunkParser.parse(TITLE, "a", List.of("1", "2", "3"));

            assertThat(texts(chunks, ChunkType.COMMENTS)).containsExactly("Title 1 2 3");
        }

        @Test
        void keepsASpaceBetweenComments() {
            // joining without a separator glued the last word of one comment to the first of the next
            List<Chunk> chunks = chunkParser.parse(TITLE, "a", List.of("same here", "thanks"));

            assertThat(texts(chunks, ChunkType.COMMENTS)).containsExactly("Title same here thanks");
        }

        @Test
        void chunksRunAcrossCommentBoundaries() {
            List<Chunk> chunks = chunkParser.parse(TITLE, "a", List.of("1 2", "3 4 5"));

            assertThat(texts(chunks, ChunkType.COMMENTS)).containsExactly("Title 1 2 3", "Title 4 5");
        }

        @Test
        void longCommentIsSplit() {
            List<Chunk> chunks = chunkParser.parse(TITLE, "a", List.of("1 2 3 4 5 6 7 8"));

            assertThat(texts(chunks, ChunkType.COMMENTS))
                    .containsExactly("Title 1 2 3", "Title 4 5 6", "Title 7 8");
        }

        @Test
        void keepsCommentOrderAndNumbersChunksFromZero() {
            List<Chunk> chunks = chunkParser.parse(TITLE, "a", List.of("x", "1 2 3 4", "y", "z"));

            List<Chunk> comments = chunks.stream().filter(c -> c.chunkType() == ChunkType.COMMENTS).toList();
            assertThat(comments).extracting(Chunk::chunk)
                    .containsExactly("Title x 1 2", "Title 3 4 y", "Title z");
            assertThat(comments).extracting(Chunk::orderNumber).containsExactly(0, 1, 2);
        }

        @Test
        void putsPostChunksBeforeCommentChunks() {
            List<Chunk> chunks = chunkParser.parse(TITLE, "A B C D", List.of("x"));

            assertThat(chunks).extracting(Chunk::chunkType)
                    .containsExactly(ChunkType.POST, ChunkType.POST, ChunkType.COMMENTS);
        }
    }

    @Test
    void givesEveryChunkItsOwnId() {
        List<Chunk> chunks = new ChunkParser(3, 1).parse(TITLE, words(10), List.of(words(10), words(2)));

        assertThat(chunks).extracting(Chunk::id).doesNotContainNull().doesNotHaveDuplicates();
    }

    @Test
    void defaultParserKeeps350WordsInOneChunk() {
        assertThat(texts(new ChunkParser().parse(TITLE, words(350), List.of()), ChunkType.POST)).hasSize(1);
        assertThat(texts(new ChunkParser().parse(TITLE, words(351), List.of()), ChunkType.POST)).hasSize(2);
    }

    /**
     * For any body size: no chunk is over the limit, neighbouring chunks share exactly
     * {@code overlap} words, and the chunks put back together give the whole body in order.
     */
    @ParameterizedTest(name = "limit {0}, overlap {1}, {2} words")
    @MethodSource("postSizes")
    void postChunksCoverTheBodyWithinTheLimit(int limit, int overlap, int size) {
        List<String> body = wordList(size);
        List<List<String>> parts = bodyParts(new ChunkParser(limit, overlap).parse(TITLE, String.join(" ", body), List.of()),
                ChunkType.POST);

        assertThat(parts).allSatisfy(part -> assertThat(part).isNotEmpty().hasSizeLessThanOrEqualTo(limit));
        for (int i = 1; i < parts.size(); i++) {
            List<String> previous = parts.get(i - 1);
            assertThat(parts.get(i)).as("chunk %d", i).hasSizeGreaterThan(overlap);
            assertThat(parts.get(i).subList(0, overlap))
                    .as("overlap between chunk %d and %d", i - 1, i)
                    .isEqualTo(previous.subList(previous.size() - overlap, previous.size()));
        }
        assertThat(joinDroppingOverlap(parts, overlap)).isEqualTo(body);
    }

    @ParameterizedTest(name = "limit {0}, {1} words")
    @MethodSource("commentSizes")
    void commentChunksCoverTheCommentWithinTheLimit(int limit, int size) {
        List<String> comment = wordList(size);
        List<List<String>> parts = bodyParts(
                new ChunkParser(limit, 0).parse(TITLE, "a", List.of(String.join(" ", comment))), ChunkType.COMMENTS);

        assertThat(parts).allSatisfy(part -> assertThat(part).isNotEmpty().hasSizeLessThanOrEqualTo(limit));
        assertThat(parts.stream().flatMap(List::stream).toList()).isEqualTo(comment);
    }

    /** The same words, spread over comments of 1, 2, 3, ... words. */
    @ParameterizedTest(name = "limit {0}, {1} words in several comments")
    @MethodSource("commentSizes")
    void commentChunksCoverAllCommentsInOrder(int limit, int size) {
        List<String> all = wordList(size);
        List<String> comments = new ArrayList<>();
        for (int start = 0, length = 1; start < size; start += length, length++) {
            comments.add(String.join(" ", all.subList(start, Math.min(start + length, size))));
        }

        List<List<String>> parts = bodyParts(new ChunkParser(limit, 0).parse(TITLE, "a", comments), ChunkType.COMMENTS);

        assertThat(parts).hasSize(Math.ceilDiv(size, limit));
        assertThat(parts).allSatisfy(part -> assertThat(part).isNotEmpty().hasSizeLessThanOrEqualTo(limit));
        assertThat(parts.stream().flatMap(List::stream).toList()).isEqualTo(all);
    }

    static Stream<Arguments> postSizes() {
        Stream<Arguments> small = IntStream.rangeClosed(1, 12).mapToObj(n -> Arguments.of(3, 1, n));
        Stream<Arguments> wideOverlap = IntStream.rangeClosed(1, 12).mapToObj(n -> Arguments.of(4, 2, n));
        Stream<Arguments> defaults = Stream.of(349, 350, 351, 699, 700, 1000)
                .map(n -> Arguments.of(350, 50, n));
        return Stream.of(small, wideOverlap, defaults).flatMap(s -> s);
    }

    static Stream<Arguments> commentSizes() {
        Stream<Arguments> small = IntStream.rangeClosed(1, 10).mapToObj(n -> Arguments.of(3, n));
        Stream<Arguments> defaults = Stream.of(349, 350, 351, 1000).map(n -> Arguments.of(350, n));
        return Stream.concat(small, defaults);
    }

    private static List<String> texts(List<Chunk> chunks, ChunkType type) {
        return chunks.stream().filter(c -> c.chunkType() == type).map(Chunk::chunk).toList();
    }

    /** The words of each chunk of this type, without the title in front. */
    private static List<List<String>> bodyParts(List<Chunk> chunks, ChunkType type) {
        return texts(chunks, type).stream()
                .peek(text -> assertThat(text).startsWith(TITLE + " "))
                .map(text -> List.of(text.substring(TITLE.length() + 1).split(" ")))
                .toList();
    }

    private static List<String> joinDroppingOverlap(List<List<String>> parts, int overlap) {
        List<String> joined = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            List<String> part = parts.get(i);
            joined.addAll(i == 0 ? part : part.subList(Math.min(overlap, part.size()), part.size()));
        }
        return joined;
    }

    private static List<String> wordList(int size) {
        return IntStream.rangeClosed(1, size).mapToObj(i -> "w" + i).toList();
    }

    private static String words(int size) {
        return String.join(" ", wordList(size));
    }
}
