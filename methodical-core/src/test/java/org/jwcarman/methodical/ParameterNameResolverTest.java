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
package org.jwcarman.methodical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.jwcarman.specular.TypeRef;

/** The names parameters are resolved by, with and without registered name resolvers. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ParameterNameResolverTest {

  @Target(ElementType.PARAMETER)
  @Retention(RetentionPolicy.RUNTIME)
  @interface ToolParam {
    String value();
  }

  public static class Service {
    public void plain(String first) {
      // fixture: name comes from the Java parameter name
    }

    public void named(@Named("viaNamed") String first) {
      // fixture: name comes from @Named
    }

    public void custom(@ToolParam("viaTool") @Named("viaNamed") String first, String second) {
      // fixture: a custom annotation on the first parameter only
    }
  }

  /** Records the name of every parameter it is asked to bind, and binds each to that name. */
  static class NameRecorder implements ParameterResolver<String> {
    final List<String> names = new ArrayList<>();

    @Override
    public Optional<Binding<String>> bind(ParameterInfo info) {
      names.add(info.name());
      return Optional.of(argument -> info.name());
    }
  }

  private static ParameterNameResolver toolParam() {
    return p -> Optional.ofNullable(p.getAnnotation(ToolParam.class)).map(ToolParam::value);
  }

  private static List<String> namesSeen(Method method, ParameterNameResolver... nameResolvers) {
    NameRecorder recorder = new NameRecorder();
    MethodInvoker.Builder<String> builder =
        MethodInvoker.builder(method, new Service(), TypeRef.of(String.class));
    for (ParameterNameResolver nameResolver : nameResolvers) {
      builder.nameResolver(nameResolver);
    }
    builder.resolver(recorder).build();
    return recorder.names;
  }

  @Test
  void java_parameter_name_is_used_by_default() throws Exception {
    assertThat(namesSeen(Service.class.getMethod("plain", String.class))).containsExactly("first");
  }

  @Test
  void named_annotation_overrides_java_name_by_default() throws Exception {
    assertThat(namesSeen(Service.class.getMethod("named", String.class)))
        .containsExactly("viaNamed");
  }

  @Test
  void registered_name_resolver_wins_over_named() throws Exception {
    Method method = Service.class.getMethod("custom", String.class, String.class);
    assertThat(namesSeen(method, toolParam())).containsExactly("viaTool", "second");
  }

  @Test
  void empty_result_falls_back_to_named_then_java_name() throws Exception {
    Method method = Service.class.getMethod("custom", String.class, String.class);
    assertThat(namesSeen(method, p -> Optional.empty())).containsExactly("viaNamed", "second");
  }

  @Test
  void name_resolvers_are_tried_in_registration_order() throws Exception {
    Method method = Service.class.getMethod("custom", String.class, String.class);
    ParameterNameResolver upper = p -> Optional.of(p.getName().toUpperCase());
    assertThat(namesSeen(method, toolParam(), upper)).containsExactly("viaTool", "SECOND");
    assertThat(namesSeen(method, upper, toolParam())).containsExactly("FIRST", "SECOND");
  }

  @Test
  void resolved_name_reaches_the_binding() throws Exception {
    Method method = Service.class.getMethod("custom", String.class, String.class);
    NameRecorder recorder = new NameRecorder();
    MethodInvoker.builder(method, new Service(), TypeRef.of(String.class))
        .nameResolver(toolParam())
        .resolver(recorder)
        .build()
        .invoke("ignored");
    assertThat(recorder.names).containsExactly("viaTool", "second");
  }

  @Test
  void null_name_resolver_is_rejected() throws Exception {
    MethodInvoker.Builder<String> builder =
        MethodInvoker.builder(
            Service.class.getMethod("plain", String.class),
            new Service(),
            TypeRef.of(String.class));
    assertThatThrownBy(() -> builder.nameResolver(null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("nameResolver");
  }
}
