/*
 * Copyright © 2026 James Carman
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jwcarman.methodical.schema;

import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.jwcarman.methodical.Argument;

/** A tool-style service used by the schema tests and the docs example. */
public class WeatherService {

  public enum Units {
    METRIC,
    IMPERIAL
  }

  /** A location, described through victools' own field handling. */
  public record Location(
      @Schema(description = "City name") @NotBlank String city,
      @Schema(description = "ISO 3166 country code") @Pattern(regexp = "[A-Z]{2}")
          String country) {}

  public record Day(String date, double high, double low, String summary) {}

  public record Forecast(Location location, Units units, List<Day> days) {}

  public Forecast forecast(
      @Parameter(description = "Where to forecast") Location location,
      @Schema(description = "How many days ahead") @Min(1) @Max(14) int days,
      @Schema(description = "Units to report in") Optional<Units> units,
      @Size(max = 200) @Nullable String note,
      String requestId,
      @Argument Object raw) {
    return new Forecast(location, units.orElse(Units.METRIC), List.of());
  }

  public void reset() {
    // Nothing to describe.
  }
}
