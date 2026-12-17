package com.relay.link;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.Optional;

@Repository
public class LinkRepository {
    private final JdbcTemplate jdbc;
    public LinkRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public void insert(Link link) {
        jdbc.update("INSERT INTO links(code,destination,created_at,expires_at,clicks) VALUES(?,?,?,?,?)",
                link.code(),link.destination(),link.createdAt(),link.expiresAt(),0L);
    }
    public Optional<Link> find(String code) {
        return jdbc.query("SELECT code,destination,created_at,expires_at,clicks FROM links WHERE code=?",
                (rs,n)->new Link(rs.getString(1),rs.getString(2),rs.getLong(3),rs.getObject(4,Long.class),rs.getLong(5)),code).stream().findFirst();
    }
    public int incrementActive(String code,long now) {
        return jdbc.update("UPDATE links SET clicks=clicks+1 WHERE code=? AND (expires_at IS NULL OR expires_at>?)",code,now);
    }
}
