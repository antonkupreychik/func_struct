package ru.sfera.platform.func_struct_cost.service;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import ru.sfera.platform.domain.User;
import ru.sfera.platform.repositories.UserRepository;

@Service
@RequiredArgsConstructor
public class CustomUserService {

    private final UserRepository userRepository;

    @Cacheable(value = "users_by_login", key = "{#root.args[0].toLowerCase()}")
    public User getUser(String userLogin) {
        return userRepository.findByLoginIgnoreCase(userLogin)
                .orElseThrow(() -> new EntityNotFoundException(String.format("No user with login '%s' exists", userLogin)));
    }
}
