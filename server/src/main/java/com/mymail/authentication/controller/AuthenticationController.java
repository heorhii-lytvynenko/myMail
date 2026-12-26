package com.mymail.authentication.controller;

import com.mymail.api.AuthenticationApi;
import com.mymail.api.model.LoginRequest;
import com.mymail.api.model.LoginResponse;
import com.mymail.api.model.SignInRequest;
import com.mymail.api.model.SignInResponse;
import com.mymail.authentication.service.AuthenticationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AuthenticationController implements AuthenticationApi {

    private final AuthenticationService authenticationService;

    @Override
    public ResponseEntity<Void> logout() {
        var authentication = (JwtAuthenticationToken)
                SecurityContextHolder.getContext().getAuthentication();
        authenticationService.logout(authentication.getToken());
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<LoginResponse> login(
            @Valid @RequestBody LoginRequest loginRequest
    ) {
        return ResponseEntity.ok(
                authenticationService.login(loginRequest)
        );
    }

    @Override
    public ResponseEntity<SignInResponse> signIn(
            @Valid @RequestBody SignInRequest signInRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(authenticationService.register(signInRequest));
    }
}
