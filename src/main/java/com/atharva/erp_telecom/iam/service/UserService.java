package com.atharva.erp_telecom.iam.service;


import com.atharva.erp_telecom.iam.persistence.entity.User;
import com.atharva.erp_telecom.iam.persistence.repository.UserRepository;
import com.atharva.erp_telecom.security.CustomUserDetails;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

// This service is only used to fetch the usernames.

@Service
public class UserService implements UserDetailsService {
    private final UserRepository userRepository;
    public UserService(UserRepository userRepository){
        this.userRepository = userRepository;
    }
    // This method is only used to fetch the UserData
    @Override
    public UserDetails loadUserByUsername(String userName) throws UsernameNotFoundException {
        User user = userRepository.findByUserName(userName)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + userName));
        return new CustomUserDetails(user);
    }
}
