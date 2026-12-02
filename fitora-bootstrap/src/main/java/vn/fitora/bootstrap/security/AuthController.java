package vn.fitora.bootstrap.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public final class AuthController {
    private final AuthService service;
    public AuthController(AuthService service) { this.service = service; }

    public record RegisterRequest(@NotBlank @Email @Size(max = 255) String email,
                                  @NotBlank String password, @Size(max = 100) String displayName) { }
    public record LoginRequest(@NotBlank @Email @Size(max = 255) String email, @NotBlank String password) { }
    public record TokenRequest(@NotBlank @Size(max = 128) String refreshToken) { }

    @PostMapping("/register")
    public ResponseEntity<AuthService.Tokens> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(org.springframework.http.CacheControl.noStore())
                .body(service.register(request.email(), request.password(), request.displayName()));
    }
    @PostMapping("/login")
    public ResponseEntity<AuthService.Tokens> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(service.login(request.email(), request.password()));
    }
    @PostMapping("/refresh")
    public ResponseEntity<AuthService.Tokens> refresh(@Valid @RequestBody TokenRequest request) {
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(service.refresh(request.refreshToken()));
    }
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody TokenRequest request) {
        service.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }
}
