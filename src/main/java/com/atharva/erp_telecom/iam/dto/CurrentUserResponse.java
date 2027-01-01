package com.atharva.erp_telecom.iam.dto;

import java.util.List;

/**
 * Who is logged in, for the start of the screens.
 *
 * @param roles     as in the token, for example ROLE_FINANCE
 * @param companies what a report can be opened for; empty for a user without a staff role
 */
public record CurrentUserResponse(String userName, String firstName, String lastName, List<String> roles,
                                  List<Company> companies) {

    public record Company(String companyCode, String companyName, String currencyCode) {
    }
}
