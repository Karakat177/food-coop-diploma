package kz.foodcoop.users;

import kz.foodcoop.shared.Role;

public record UserView(long id, Role role, String displayName, Long districtId, boolean active, boolean socialVerified) {}
