package com.raktsetu.controller;

import com.raktsetu.dto.auth.LoginRequest;
import com.raktsetu.dto.auth.LoginResponse;
import com.raktsetu.service.UserLoginService;
import com.raktsetu.security.JwtService;
import com.raktsetu.security.AssistanceRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class LoginController {
    private final UserLoginService loginService;
    private final JwtService jwtService;
    private final AssistanceRateLimiter attempts = new AssistanceRateLimiter(40);

    public LoginController(UserLoginService loginService, JwtService jwtService) {
        this.loginService = loginService;
        this.jwtService = jwtService;
    }

    @GetMapping("/me")
    public ResponseEntity<UserLoginService.AccountDetails> account(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(loginService.account(jwt.getSubject()));
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest servletRequest) {
        attempts.acquire(servletRequest.getRemoteAddr());
        var authenticated = loginService.login(request);
        LoginResponse user = authenticated.user();
        LoginResponse response = new LoginResponse(user.status(), user.message(), user.userId(),
                user.name(), user.email(), user.role(), user.verified(),
                jwtService.createAccessToken(user, authenticated.version()), "Bearer", jwtService.getTtlSeconds());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
    }
}
