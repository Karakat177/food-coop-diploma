package kz.foodcoop.users;

public record SocialStatusDecided(long userId, boolean approved, String reason) {}
