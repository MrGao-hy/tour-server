package com.tour.server.security;

import lombok.Data;
import java.util.List;

@Data
public class LoginUser {
    private String userId;
    private String userName;
    private List<String> roles;

    public boolean hasRole(String role) {
        return roles != null && roles.contains(role);
    }

    public boolean isAdmin() {
        return hasRole("admin");
    }
}
