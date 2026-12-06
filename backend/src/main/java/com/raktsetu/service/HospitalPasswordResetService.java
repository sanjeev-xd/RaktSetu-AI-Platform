package com.raktsetu.service;

import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;

@Service
public class HospitalPasswordResetService {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AccountSessionService sessions;

    public HospitalPasswordResetService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                                        AccountSessionService sessions) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.sessions = sessions;
    }

    @Transactional
    public void resetHospitalPassword(String emailValue, String newPassword) {
        String email = emailValue == null ? "" : emailValue.trim().toLowerCase(Locale.ROOT);
        if (email.isBlank()) {
            throw new IllegalArgumentException("A target hospital email is required");
        }
        if (newPassword == null || newPassword.length() < 12 || newPassword.length() > 72) {
            throw new IllegalArgumentException("New password must be between 12 and 72 characters");
        }

        User user = userRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No user exists for the requested hospital email"));
        if (user.getRole() != UserRole.HOSPITAL) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Password reset utility only accepts HOSPITAL accounts");
        }

        user.updatePasswordHash(passwordEncoder.encode(newPassword));
        sessions.invalidate(user.getId());
    }
}
