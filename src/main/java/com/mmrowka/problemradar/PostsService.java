package com.mmrowka.problemradar;

import com.mmrowka.problemradar.posts.PostsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PostsService {

    private final PostsRepository postsRepository;

    public Long countPosts(String phrase) {
        return postsRepository.countPosts(phrase);
    }
}
