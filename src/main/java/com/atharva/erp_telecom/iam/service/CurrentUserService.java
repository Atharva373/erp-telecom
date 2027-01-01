package com.atharva.erp_telecom.iam.service;

import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import com.atharva.erp_telecom.finance.persistence.repository.CompanyRepository;
import com.atharva.erp_telecom.iam.dto.CurrentUserResponse;
import com.atharva.erp_telecom.iam.persistence.entity.Role;
import com.atharva.erp_telecom.iam.persistence.entity.User;
import com.atharva.erp_telecom.iam.persistence.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CurrentUserService {

    private final UserRepository users;
    private final CompanyRepository companies;

    @Transactional(readOnly = true)
    public CurrentUserResponse describe(String userName) {
        User user = users.findByUserName(userName)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userName));
        List<String> roles = user.getRoles().stream().map(Role::getRoleName).sorted().toList();
        // Anyone can register and then has only ROLE_USER. The list of companies is not for them.
        boolean staff = roles.stream().anyMatch(role -> !role.equals(UserAuthService.DEFAULT_ROLE));
        return new CurrentUserResponse(user.getUserName(), user.getUserFirstName(), user.getUserLastName(), roles,
                staff ? companies.findAll(Sort.by("companyCode")).stream().map(CurrentUserService::company).toList()
                        : List.of());
    }

    private static CurrentUserResponse.Company company(CompanyEntity c) {
        return new CurrentUserResponse.Company(c.getCompanyCode(), c.getCompanyName(), c.getCurrencyCode());
    }
}
