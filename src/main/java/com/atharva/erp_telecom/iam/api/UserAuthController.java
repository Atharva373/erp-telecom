package com.atharva.erp_telecom.iam.api;


import com.atharva.erp_telecom.iam.dto.AuthRequest;
import com.atharva.erp_telecom.iam.dto.AuthResponse;
import com.atharva.erp_telecom.iam.dto.RegisterRequest;
import com.atharva.erp_telecom.iam.dto.RegisterResponse;
import com.atharva.erp_telecom.iam.persistence.entity.User;
import com.atharva.erp_telecom.iam.service.UserAuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Set;

@lombok.extern.slf4j.Slf4j
@RestController
@RequestMapping("/users")
public class UserAuthController {

    private final UserAuthService userAuthService;

    public UserAuthController(UserAuthService userAuthService) {
        this.userAuthService = userAuthService;
    }

    // Endpoint to create a new user. Roles are never read from the request: every new user gets ROLE_USER.
    @PostMapping("/register")
    public ResponseEntity<RegisterResponse> register(@Valid @RequestBody RegisterRequest request) {
        User userToSend = new User();
        userToSend.setUserName(request.getUserName());
        userToSend.setPassword(request.getPassword());
        userToSend.setUserFirstName(request.getUserFirstName());
        userToSend.setUserLastName(request.getUserLastName());

        RegisterResponse response = userAuthService.registerNewUser(userToSend);

        return new ResponseEntity<>(response,HttpStatus.CREATED);
    }

    // Endpoint for an ADMIN to change the roles of an existing user.
    @PutMapping("/{userName}/roles")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<RegisterResponse> assignRoles(@PathVariable String userName, @RequestBody Set<String> roleNames) {
        return ResponseEntity.ok(userAuthService.assignRoles(userName, roleNames));
    }

    // Endpoint to authenticate an exiting user and return a JWT token
    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody AuthRequest authRequest){
        // Never log the password or the token: logs are shipped, kept and read by many people.
        log.info("Login attempt for user={}", authRequest.getUsername());
        String jwtToken = userAuthService.authenticate(authRequest.getUsername(),authRequest.getPassword());
        return new ResponseEntity<>(new AuthResponse(jwtToken),HttpStatus.OK);
    }
}
