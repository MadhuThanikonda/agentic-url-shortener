package com.relay.link;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
class LinkServiceTest {
    @Test void validatesAndRejectsUnsafeURLs(){
        var repo=mock(LinkRepository.class);var service=new LinkService(repo);
        for(String url:new String[]{"file:///tmp/a","https://user:pass@example.com","https://example.com\\@evil.com","https://example.com/\n"}) assertThrows(IllegalArgumentException.class,()->service.create(url,null,null));
        verifyNoInteractions(repo);
    }
    @Test void boundedCollisionRetries(){
        var repo=mock(LinkRepository.class);doThrow(new DuplicateKeyException("collision")).when(repo).insert(any());
        var service=new LinkService(repo);assertThrows(LinkService.Conflict.class,()->service.create("https://example.com",null,null));verify(repo,times(5)).insert(any());
    }
}
