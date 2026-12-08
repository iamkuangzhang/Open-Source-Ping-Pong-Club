package org.opensourcepingpong.competition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Guards the bean validation contract of the competition request against the column widths in V4. */
class CompetitionCreateValidationTest {
  private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

  @Test
  void locationLongerThanTheColumnWidthIsRejectedBeforePersistence() {
    var violations = validator.validate(request("球".repeat(201)));

    assertEquals(1, violations.size());
    assertEquals("location", violations.iterator().next().getPropertyPath().toString());
  }

  @Test
  void locationOfExactlyTheColumnWidthIsAccepted() {
    assertTrue(validator.validate(request("球".repeat(200))).isEmpty());
  }

  private static CompetitionController.Create request(String location) {
    Instant now = Instant.now();
    return new CompetitionController.Create("周末积分赛", null, CompetitionType.RATED,
        CompetitionFormat.SINGLE_ELIMINATION, "PUBLIC", false, 8, 5, location,
        now, now.plusSeconds(3600), now.plusSeconds(7200), null);
  }
}
