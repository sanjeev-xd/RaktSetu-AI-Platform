package com.raktsetu.service;

import com.raktsetu.dto.auth.LoginRequest;
import com.raktsetu.dto.auth.LoginResponse;
import com.raktsetu.entity.User;
import com.raktsetu.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;

@Service
public class UserLoginService {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AccountSessionService sessions;

    public UserLoginService(UserRepository userRepository, PasswordEncoder passwordEncoder, AccountSessionService sessions) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.sessions = sessions;
    }

    @Transactional
    public AuthenticatedAccount login(LoginRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No account exists for this email"));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Incorrect password");
        }
        if (!user.isEnabled() || sessions.isDeletionRestricted(user.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This account is disabled");
        }

        return new AuthenticatedAccount(new LoginResponse("SUCCESS", "Login successful", user.getId(), user.getName(),
                user.getEmail(), user.getRole(), user.isVerified()), sessions.version(user.getId()));
    }

    @Transactional(readOnly = true)
    public AccountDetails account(String email) {
        User user = userRepository.findByEmail(email)
                .filter(sessions::operational)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Account unavailable"));
        return new AccountDetails(user.getName(), user.getEmail(), user.getPhone());
    }

    public record AccountDetails(String name, String email, String phone) {}
    public record AuthenticatedAccount(LoginResponse user, long version) {}
}
