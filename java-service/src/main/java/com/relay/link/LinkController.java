package com.relay.link;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;

@RestController
@SecurityScheme(name="apiKey",type=SecuritySchemeType.APIKEY,paramName="X-API-Key",in=io.swagger.v3.oas.annotations.enums.SecuritySchemeIn.HEADER)
public class LinkController {
    private final LinkService service;
    private final String apiKey;
    public LinkController(LinkService service,@Value("${relay.api-key}") String key){this.service=service;this.apiKey=key;}
    public record CreateRequest(@NotBlank @Size(max=2048) String destination,@Size(max=24) String alias,Long ttlSeconds){}
    private void authorize(String supplied){
        if(apiKey.isBlank() || !MessageDigest.isEqual(apiKey.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8))) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid API key");
    }
    @GetMapping("/health") public Map<String,String> health(){return Map.of("status","ok");}
    @PostMapping("/api/links") @ResponseStatus(HttpStatus.CREATED) @SecurityRequirement(name="apiKey")
    public Link create(@RequestHeader(value="X-API-Key",defaultValue="")String key,@Valid @RequestBody CreateRequest req){
        authorize(key);return service.create(req.destination(),req.alias(),req.ttlSeconds());
    }
    @GetMapping("/api/links/{code}") @SecurityRequirement(name="apiKey")
    public Link stats(@RequestHeader(value="X-API-Key",defaultValue="")String key,@PathVariable String code){authorize(key);return service.stats(code);}
    @GetMapping("/r/{code}")
    public ResponseEntity<Void> redirect(@PathVariable String code){return ResponseEntity.status(302).location(URI.create(service.redirect(code))).cacheControl(CacheControl.noStore()).build();}
    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(HttpStatus.BAD_REQUEST) public Map<String,String> invalid(IllegalArgumentException e){return Map.of("detail",e.getMessage());}
    @ExceptionHandler(LinkService.Missing.class) @ResponseStatus(HttpStatus.NOT_FOUND) public Map<String,String> missing(){return Map.of("detail","Link missing or expired");}
    @ExceptionHandler(LinkService.Conflict.class) @ResponseStatus(HttpStatus.CONFLICT) public Map<String,String> conflict(LinkService.Conflict e){return Map.of("detail",e.getMessage());}
}
