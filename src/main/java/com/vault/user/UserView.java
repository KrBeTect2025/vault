package com.vault.user;

/** What the API shows about a user. The password hash never leaves the server. */
public record UserView(Long id, String fullName, String email, String phone, Role role) {

    public static UserView of(User user) {
        return new UserView(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(), user.getRole());
    }
}
