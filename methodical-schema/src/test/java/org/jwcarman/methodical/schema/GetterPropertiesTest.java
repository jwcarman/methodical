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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.jwcarman.methodical.MethodInvoker;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

/** Properties the mapper writes by a getter that no field is behind. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GetterPropertiesTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final JsonSchemas schemas =
      JsonSchemas.builder(mapper)
          .annotations(new JakartaValidationAnnotations())
          .annotations(new OpenApiAnnotations())
          .build();
  private final JsonSchemas strict = JsonSchemas.builder(mapper).requireProperties().build();

  private void assertSchema(JsonNode actual, String expected) {
    assertThat(mapper.readTree(actual.toString())).isEqualTo(mapper.readTree(expected));
  }

  private void assertDescribesWhatIsWritten(Object value) {
    JsonNode schema = strict.forWriting(value.getClass());
    List<String> written = List.copyOf(mapper.valueToTree(value).propertyNames());

    assertThat(schema.path("properties").propertyNames())
        .containsExactlyInAnyOrderElementsOf(written);
    assertThat(schema.path("required").valueStream().map(JsonNode::asString))
        .containsExactlyInAnyOrderElementsOf(written);
  }

  public static class Order {
    private static final int COUNT = 1;
    private final int quantity = 2;
    private final transient int weight = 3;
    private final int unitPrice = 5;

    public int getQuantity() {
      return quantity;
    }

    public int getWeight() {
      return weight;
    }

    public int getCOUNT() {
      return COUNT;
    }

    public int getPrice() {
      return unitPrice;
    }

    public int getTotal() {
      return quantity * unitPrice;
    }

    public int getTotal(int discount) {
      return getTotal() - discount;
    }

    public boolean isLarge() {
      return false;
    }

    public String describe() {
      return "not a property";
    }

    @JsonProperty("code")
    int code() {
      return 7;
    }

    @JsonIgnore
    public int getHidden() {
      return 0;
    }
  }

  public static class Rush extends Order {
    @Override
    public int getTotal() {
      return 20;
    }

    public String getCarrier() {
      return "air";
    }
  }

  public record Line(int count) {
    public int getDoubled() {
      return count * 2;
    }
  }

  public interface Shape {
    double getArea();

    default String getName() {
      return "shape";
    }
  }

  public static class Square implements Shape {
    @Override
    public double getArea() {
      return 1;
    }
  }

  @Test
  void are_described_as_the_mapper_writes_them() {
    assertDescribesWhatIsWritten(new Order());
    assertDescribesWhatIsWritten(new Rush());
    assertDescribesWhatIsWritten(new Line(1));
    assertDescribesWhatIsWritten(new Square());
    assertSchema(
        strict.forWriting(Shape.class),
        """
        {
          "type": "object",
          "properties": {"area": {"type": "number"}, "name": {"type": "string"}},
          "required": ["area", "name"]
        }
        """);
  }

  @Test
  void are_named_by_the_mappers_strategy() {
    ObjectMapper snake =
        JsonMapper.builder().propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build();

    assertThat(
            JsonSchemas.create(snake).forWriting(Checked.class).path("properties").propertyNames())
        .contains("short_name");
  }

  @Test
  void are_not_described_as_read() {
    assertThat(schemas.forReading(Order.class).path("properties").propertyNames())
        .doesNotContain("total", "large", "code", "price");
    assertSchema(schemas.forReading(Shape.class), "{\"type\": \"object\"}");
  }

  public static class Service {
    public Line line() {
      return new Line(1);
    }
  }

  @Test
  void are_in_a_methods_result() throws NoSuchMethodException {
    MethodInvoker<JsonNode> invoker =
        MethodInvoker.builder(Service.class.getMethod("line"), new Service(), JsonNode.class)
            .build();

    assertThat(
            MethodSchemas.create(mapper).returns(invoker).orElseThrow().at("/properties/doubled"))
        .hasToString("{\"type\":\"integer\"}");
  }

  public static class Loose {
    public Optional<String> getNick() {
      return Optional.empty();
    }

    public @Nullable String getNote() {
      return null;
    }

    public List<@Nullable String> getItems() {
      return List.of();
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public String getMaybe() {
      return null;
    }
  }

  @Test
  void can_be_null_or_left_out_as_a_field_can() {
    assertSchema(
        strict.forWriting(Loose.class),
        """
        {
          "type": "object",
          "properties": {
            "items": {"type": "array", "items": {"type": "string"}},
            "maybe": {"type": "string"},
            "nick": {"type": ["string", "null"]},
            "note": {"type": ["string", "null"]}
          },
          "required": ["items"]
        }
        """);
  }

  public static class Checked {
    @Size(max = 3)
    @Schema(description = "A short name")
    public String getShortName() {
      return "abc";
    }

    @Max(9)
    @NotNull
    public Integer getDigit() {
      return 1;
    }

    @AssertTrue
    public boolean isValid() {
      return true;
    }

    public Map<@Size(max = 2) String, @Max(5) Integer> getRatings() {
      return Map.of();
    }
  }

  @Test
  void carry_their_annotations() {
    assertSchema(
        schemas.forWriting(Checked.class),
        """
        {
          "type": "object",
          "properties": {
            "digit": {"type": "integer", "maximum": 9},
            "ratings": {
              "type": "object",
              "propertyNames": {"maxLength": 2},
              "additionalProperties": {"type": "integer", "maximum": 5}
            },
            "shortName": {"type": "string", "maxLength": 3, "description": "A short name"},
            "valid": {"type": "boolean", "const": true}
          },
          "required": ["digit"]
        }
        """);
  }

  public static class Base {
    public Object getValue() {
      return 1;
    }
  }

  /** Its getter has a bridge method, which carries the same annotation. */
  public static class Narrowed extends Base {
    @Override
    @Size(max = 2)
    public String getValue() {
      return "ab";
    }
  }

  @Test
  void can_narrow_an_inherited_one() {
    assertSchema(
        schemas.forWriting(Narrowed.class).get("properties"),
        "{\"value\": {\"type\": \"string\", \"maxLength\": 2}}");
  }

  public static class Dated {
    @Past
    public LocalDate getSince() {
      return LocalDate.EPOCH;
    }
  }

  public static class IgnoredCheck {
    @JsonIgnore
    @AssertTrue
    public boolean isValid() {
      return true;
    }
  }

  public interface Limited {
    @Size(max = 2)
    String getCode();
  }

  /** The constraint it inherits is not on the getter the mapper finds. */
  public static class Inheriting implements Limited {
    @Override
    public String getCode() {
      return "ab";
    }
  }

  @Test
  void with_a_constraint_no_schema_enforces_are_refused() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> schemas.forWriting(Dated.class))
        .withMessageStartingWith("Cannot describe getter 'getSince' of " + Dated.class.getName())
        .withMessageContaining("@Past");
  }

  @ParameterizedTest
  @ValueSource(classes = {IgnoredCheck.class, Inheriting.class})
  void with_a_constraint_that_is_not_described_are_refused(Class<?> type) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> schemas.forWriting(type))
        .withMessageStartingWith("Cannot describe ");
  }

  public static class Open {
    private final Map<String, Integer> others = new TreeMap<>(Map.of("other", 1));

    public int getKnown() {
      return 1;
    }

    @JsonAnyGetter
    public Map<String, Integer> getAny() {
      return others;
    }
  }

  @Test
  void an_any_getter_is_not_a_property() {
    assertThat(strict.forWriting(Open.class).path("properties").propertyNames())
        .containsExactly("known");
  }

  public static class Wrapping {
    @JsonUnwrapped
    public Line getLine() {
      return new Line(1);
    }
  }

  @Test
  void an_unwrapped_one_is_not_a_property_but_its_own_are() {
    assertThat(strict.forWriting(Wrapping.class).path("properties").propertyNames())
        .containsExactly("count", "doubled");
  }

  @Test
  void one_of_a_field_your_settings_ignore_stays_out() {
    JsonSchemas ignoring =
        JsonSchemas.builder(mapper)
            .configure(config ->
                config
                    .forFields()
                    .withIgnoreCheck(field -> field.getDeclaredName().equals("quantity")))
            .build();

    assertThat(ignoring.forWriting(Order.class).path("properties").propertyNames())
        .contains("total")
        .doesNotContain("quantity");
  }

  @ParameterizedTest
  @ValueSource(classes = {Map.class, Map.Entry.class, AtomicReference.class})
  void a_type_the_mapper_writes_in_another_way_has_none(Class<?> type) {
    assertSchema(strict.forWriting(type), "{\"type\": \"object\"}");
  }
}
