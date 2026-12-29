package com.raktsetu.service;

import com.raktsetu.dto.auth.RegistrationRequest;
import com.raktsetu.dto.auth.RegistrationResponse;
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
@org.springframework.context.annotation.Profile("!pilot")
public class UserRegistrationService {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserRegistrationService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public RegistrationResponse register(RegistrationRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        String phone = request.phone().trim();

        if (request.role() == UserRole.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "ADMIN accounts cannot be created through public registration");
        }
        if (userRepository.existsByEmail(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email is already registered");
        }
        if (userRepository.existsByPhone(phone)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Phone is already registered");
        }

        User user = new User(request.name().trim(), email, phone,
                passwordEncoder.encode(request.password()), request.role());
        User saved = userRepository.save(user);

        return new RegistrationResponse(saved.getId(), saved.getName(), saved.getEmail(),
                saved.getPhone(), saved.getRole(), saved.isVerified(), saved.getCreatedAt());
    }
}
