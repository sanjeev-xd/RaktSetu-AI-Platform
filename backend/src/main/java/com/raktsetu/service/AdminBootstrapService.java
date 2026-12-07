package com.raktsetu.service;

import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.regex.Pattern;

@Service
public class AdminBootstrapService {
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^[0-9+()\\- ]{7,20}$");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AdminBootstrapService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public BootstrapResult createIfAbsent(String emailValue, String phoneValue, String password) {
        String email = emailValue == null ? "" : emailValue.trim().toLowerCase(Locale.ROOT);
        String phone = phoneValue == null ? "" : phoneValue.trim();
        validate(email, phone, password);

        var existingForEmail = userRepository.findByEmail(email);
        if (existingForEmail.isPresent()) {
            if (existingForEmail.get().getRole() == UserRole.ADMIN) {
                return BootstrapResult.ALREADY_BOOTSTRAPPED;
            }
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The bootstrap email already belongs to a non-admin account; refusing to promote it");
        }

        if (userRepository.existsByRole(UserRole.ADMIN)) {
            return BootstrapResult.ALREADY_BOOTSTRAPPED;
        }
        if (userRepository.existsByPhone(phone)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The bootstrap phone number is already registered");
        }

        User admin = new User("Local Development Admin", email, phone,
                passwordEncoder.encode(password), UserRole.ADMIN);
        userRepository.save(admin);
        return BootstrapResult.CREATED;
    }

    private void validate(String email, String phone, String password) {
        if (!EMAIL_PATTERN.matcher(email).matches() || email.length() > 254) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid admin bootstrap email is required");
        }
        if (!PHONE_PATTERN.matcher(phone).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid admin bootstrap phone is required");
        }
        if (password == null || password.length() < 12 || password.length() > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Admin bootstrap password must be between 12 and 72 characters");
        }
    }

    public enum BootstrapResult {
        CREATED,
        ALREADY_BOOTSTRAPPED
    }
}
