package kz.foodcoop.foodsharing;

public record ReservationExpired(long reservationId, long familyId, String itemName) {}
