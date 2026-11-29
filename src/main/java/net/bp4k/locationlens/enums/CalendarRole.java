package net.bp4k.locationlens.enums;

import java.util.Objects;

/**
 * A user's role on a calendar. Roles are ordered: OWNER &gt; EDITOR &gt;
 * VIEWER. Each role includes everything the roles below it allow.
 */
public enum CalendarRole {
    OWNER,
    EDITOR,
    VIEWER;

    /**
     * Whether this role includes everything {@code required} allows. For
     * example, {@code EDITOR.grants(VIEWER)} is true and
     * {@code EDITOR.grants(OWNER)} is false. The ranking is explicit, not
     * based on declaration order.
     *
     * @param required the minimum role needed; must not be null
     * @return true when this role is at least {@code required}
     */
    public boolean grants(CalendarRole required) {
        // RD1: N = required == null; NullPointerException when N
        Objects.requireNonNull(required, "required role");
        // RD2: GE = this rank >= required rank (covered by CalendarRoleTest)
        return rank() >= required.rank();
    }

    /** Explicit ranking, so reordering the constants cannot change access. */
    private int rank() {
        return switch (this) {
            case OWNER -> 3;
            case EDITOR -> 2;
            case VIEWER -> 1;
        };
    }
}
