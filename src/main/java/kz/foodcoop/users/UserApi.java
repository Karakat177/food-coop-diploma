package kz.foodcoop.users;

import java.util.Collection;
import java.util.Map;

/** What other modules may ask about users. */
public interface UserApi {
    UserView get(long userId);

    Map<Long, String> names(Collection<Long> userIds);

    void requireDistrict(long districtId);
}
