package net.bp4k.locationlens.enums;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Tests of {@link CalendarRole#grants}. Test IDs G1 to G10 match the
 * approved plan.
 *
 * <p>These also give MC/DC coverage of the two decisions in {@code grants},
 * whose labels match the {@code // RDn} comments in {@code CalendarRole}:
 * <pre>
 * Decision                     | Rows                                 | Shows
 * RD1: N = required == null    | G10 (N=T, NPE) / G1 to G9 (N=F)      | N
 * RD2: GE = rank >= rank       | G4 (F: EDITOR < OWNER), G5 (T: equal),| GE (G4/G5)
 *                              | G2 (T: OWNER > EDITOR, boundary)     |
 * </pre>
 * G1 to G9 also run every case of the {@code rank()} switch, both as the
 * receiver and as the argument.
 */
class CalendarRoleTest {

    // G1 to G9: the full 3x3 table. A role grants itself and every role
    // below it (OWNER > EDITOR > VIEWER).
    @ParameterizedTest(name = "{0}.grants({1}) = {2}")
    @CsvSource({
        "OWNER,  OWNER,  true",   // G1
        "OWNER,  EDITOR, true",   // G2
        "OWNER,  VIEWER, true",   // G3
        "EDITOR, OWNER,  false",  // G4
        "EDITOR, EDITOR, true",   // G5
        "EDITOR, VIEWER, true",   // G6
        "VIEWER, OWNER,  false",  // G7
        "VIEWER, EDITOR, false",  // G8
        "VIEWER, VIEWER, true",   // G9
    })
    void grantsFollowsRoleRanking(
            CalendarRole role, CalendarRole required, boolean expected) {
        assertEquals(expected, role.grants(required));
    }

    // G10
    @Test
    void grantsNullIsRejected() {
        assertThrows(NullPointerException.class,
                () -> CalendarRole.EDITOR.grants(null));
    }
}
