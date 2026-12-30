package kz.foodcoop.shared;

import org.springframework.security.core.context.SecurityContextHolder;

/** The signed-in user. Controllers call {@link #get()} and pass it to services. */
public record CurrentUser(long id, Role role) {

    public static CurrentUser get() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CurrentUser user) return user;
        throw ApiException.unauthorized("UNAUTHORIZED");
    }

    public boolean is(Role other) { return role == other; }
}
