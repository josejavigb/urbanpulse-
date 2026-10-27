package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.auth.AuthService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
class UserController {

    private final AuthService authService;

    UserController(AuthService authService) {
        this.authService = authService;
    }

    // El frontend lo usa para saber quién ha iniciado sesión y con qué rol (spec identity/003)
    @GetMapping("/me")
    UserResponse me() {
        return UserResponse.from(authService.currentUser());
    }
}
