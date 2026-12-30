package kz.foodcoop.shared;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Makes operations on one object (for example one pool) run one after another. The lock is held until the
 * transaction ends. Always take it BEFORE loading the entities, so that they are read in their latest state.
 */
@Component
@RequiredArgsConstructor
public class Locks {
    private final JdbcTemplate jdbc;

    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(String kind, long id) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> { }, kind + ":" + id);
    }
}
