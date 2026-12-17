package com.relay.link;
import java.net.URI;
import java.security.SecureRandom;
import java.time.Instant;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LinkService {
    private static final String ALPHABET="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private final SecureRandom random = new SecureRandom();
    private final LinkRepository repository;
    public LinkService(LinkRepository repository) { this.repository=repository; }
    public Link create(String url,String alias,Long ttl) {
        validate(url);
        if(alias!=null && !alias.matches("[A-Za-z0-9]{4,24}")) throw new IllegalArgumentException("Alias must be 4–24 ASCII letters or digits");
        long now=Instant.now().getEpochSecond();
        Long expiry=ExpiryPolicy.expiration(now,ttl);
        for(int i=0;i<5;i++) {
            var code=alias==null?randomCode():alias;
            var link=new Link(code,url,now,expiry,0);
            try { repository.insert(link); return link; }
            catch(DuplicateKeyException e) { if(alias!=null) throw new Conflict("Alias already exists"); }
        }
        throw new Conflict("Code collision; retry request");
    }
    public Link stats(String code) { return repository.find(code).orElseThrow(Missing::new); }
    @Transactional
    public String redirect(String code) {
        if(repository.incrementActive(code,Instant.now().getEpochSecond())!=1) throw new Missing();
        return stats(code).destination();
    }
    static void validate(String url) {
        if(url==null||url.length()>2048||url.contains("\\")||url.chars().anyMatch(c->Character.isWhitespace(c)||Character.isISOControl(c))) throw new IllegalArgumentException("Invalid destination");
        try {
            URI u=URI.create(url);
            if(!("http".equalsIgnoreCase(u.getScheme())||"https".equalsIgnoreCase(u.getScheme()))||u.getHost()==null||u.getUserInfo()!=null||u.getPort()>65535) throw new IllegalArgumentException("Absolute HTTP(S) URL required, without credentials");
        } catch(IllegalArgumentException e) { throw new IllegalArgumentException("Invalid HTTP(S) destination"); }
    }
    private String randomCode() { StringBuilder s=new StringBuilder(); for(int i=0;i<8;i++) s.append(ALPHABET.charAt(random.nextInt(ALPHABET.length()))); return s.toString(); }
    public static class Missing extends RuntimeException {}
    public static class Conflict extends RuntimeException { Conflict(String message){super(message);} }
}
