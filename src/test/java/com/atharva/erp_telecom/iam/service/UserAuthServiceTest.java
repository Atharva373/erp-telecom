package com.atharva.erp_telecom.iam.service;

import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.exception.custom_exceptions.RoleNotFoundException;
import com.atharva.erp_telecom.exception.custom_exceptions.UserAlreadyExistsException;
import com.atharva.erp_telecom.iam.persistence.entity.Role;
import com.atharva.erp_telecom.iam.persistence.entity.User;
import com.atharva.erp_telecom.iam.persistence.repository.RoleRepository;
import com.atharva.erp_telecom.iam.persistence.repository.UserRepository;
import com.atharva.erp_telecom.security.JwtUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserAuthServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private AuthenticationManager authenticationManager;
    @Mock private UserService userService;
    @Mock private JwtUtils jwtUtils;

    @InjectMocks private UserAuthService service;

    private static User newUser(String name) {
        User user = new User();
        user.setUserName(name);
        user.setPassword("plain-password");
        return user;
    }

    private static Set<String> roleNamesOf(User user) {
        return user.getRoles().stream().map(Role::getRoleName).collect(Collectors.toSet());
    }

    @Test
    void registerNewUser_assignsOnlyDefaultRole_andEncodesPassword() {
        when(userRepository.existsByUserName("alice")).thenReturn(false);
        when(passwordEncoder.encode("plain-password")).thenReturn("hashed");
        when(roleRepository.findByRoleName("ROLE_USER")).thenReturn(Optional.of(new Role("ROLE_USER")));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        service.registerNewUser(newUser("alice"));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        assertEquals(Set.of("ROLE_USER"), roleNamesOf(saved.getValue()));
        assertEquals("hashed", saved.getValue().getPassword());
        assertTrue(saved.getValue().getEnabled());
        // The service must never look up an elevated role while registering.
        verify(roleRepository, never()).findByRoleName("ROLE_ADMIN");
    }

    @Test
    void registerNewUser_rejectsExistingUserName() {
        when(userRepository.existsByUserName("alice")).thenReturn(true);

        assertThrows(UserAlreadyExistsException.class, () -> service.registerNewUser(newUser("alice")));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void registerNewUser_failsWhenDefaultRoleIsMissingFromDatabase() {
        when(userRepository.existsByUserName("alice")).thenReturn(false);
        when(passwordEncoder.encode("plain-password")).thenReturn("hashed");
        when(roleRepository.findByRoleName("ROLE_USER")).thenReturn(Optional.empty());

        assertThrows(RoleNotFoundException.class, () -> service.registerNewUser(newUser("alice")));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void assignRoles_replacesRolesOfExistingUser() {
        User existing = newUser("alice");
        existing.setRoles(Set.of(new Role("ROLE_USER")));
        when(userRepository.findByUserName("alice")).thenReturn(Optional.of(existing));
        when(roleRepository.findByRoleName("ROLE_CONSULTANT")).thenReturn(Optional.of(new Role("ROLE_CONSULTANT")));

        service.assignRoles("alice", Set.of("ROLE_CONSULTANT"));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        assertEquals(Set.of("ROLE_CONSULTANT"), roleNamesOf(saved.getValue()));
    }

    @Test
    void assignRoles_unknownRole_changesNothing() {
        User existing = newUser("alice");
        when(userRepository.findByUserName("alice")).thenReturn(Optional.of(existing));
        when(roleRepository.findByRoleName("ROLE_FAKE")).thenReturn(Optional.empty());

        assertThrows(RoleNotFoundException.class, () -> service.assignRoles("alice", Set.of("ROLE_FAKE")));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void assignRoles_unknownUser_isNotFound() {
        when(userRepository.findByUserName("ghost")).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service.assignRoles("ghost", Set.of("ROLE_USER")));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void assignRoles_emptyRoleSet_isRejected() {
        when(userRepository.findByUserName("alice")).thenReturn(Optional.of(newUser("alice")));

        assertThrows(RoleNotFoundException.class, () -> service.assignRoles("alice", Set.of()));
        verify(userRepository, never()).save(any(User.class));
    }
}
