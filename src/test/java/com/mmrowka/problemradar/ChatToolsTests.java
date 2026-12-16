package com.mmrowka.problemradar;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import org.junit.jupiter.api.Test;

class ChatToolsTests {

    private final PostsService postsService = mock(PostsService.class);

    private final ChatTools chatTools = new ChatTools(postsService);

    @Test
    void rejectsEmptyKeyword() {
        assertThatThrownBy(() -> chatTools.countPosts(""))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(postsService);
    }
}
