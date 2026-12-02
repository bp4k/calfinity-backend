package net.bp4k.locationlens.caldav;

import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/caldav-credentials")
public class CalDavCredentialController {
    private final CalDavStore store;
    public CalDavCredentialController(CalDavStore store) { this.store = store; }
    @GetMapping
    public ResponseEntity<List<CalDavStore.Credential>> list(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(store.credentials(jwt.getSubject()));
    }
    @PostMapping
    public ResponseEntity<CalDavStore.Created> create(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(store.createCredential(jwt.getSubject()));
    }
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        store.revoke(jwt.getSubject(), id);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
