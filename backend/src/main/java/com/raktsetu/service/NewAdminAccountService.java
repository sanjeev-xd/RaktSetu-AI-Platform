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
import java.util.regex.Pattern;

@Service
public class NewAdminAccountService {
    public static final String ADMIN_EMAIL = "admin@raktsetu.com";
    public static final String ADMIN_NAME = "RaktSetu Administrator";
    private static final Pattern PHONE_PATTERN = Pattern.compile("^[0-9+()\\- ]{7,20}$");

    private final UserRepository users;
    private final PasswordEncoder encoder;

    public NewAdminAccountService(UserRepository users, PasswordEncoder encoder) {
        this.users = users;
        this.encoder = encoder;
    }

    @Transactional
    public void create(String phoneValue, String password) {
        if (password == null || password.length() < 12 || password.length() > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "NEW_ADMIN_PASSWORD must be between 12 and 72 characters");
        }
        String phone = phoneValue == null ? "" : phoneValue.trim();
        if (!PHONE_PATTERN.matcher(phone).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "NEW_ADMIN_PHONE must be a valid phone number (7 to 20 characters)");
        }
        if (users.existsByEmail(ADMIN_EMAIL)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The replacement admin email is already registered; no account was changed");
        }
        if (users.existsByPhone(phone)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "NEW_ADMIN_PHONE is already registered; no account was changed");
        }

        User admin = new User(ADMIN_NAME, ADMIN_EMAIL.toLowerCase(Locale.ROOT), phone,
                encoder.encode(password), UserRole.ADMIN);
        admin.markVerified();
        users.saveAndFlush(admin);
    }
}
