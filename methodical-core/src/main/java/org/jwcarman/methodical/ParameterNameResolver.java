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

import java.lang.reflect.Parameter;
import java.util.Optional;

/**
 * Supplies the name a parameter is resolved by, such as the key a JSON resolver looks up. Register
 * one with {@link MethodInvoker.Builder#nameResolver(ParameterNameResolver)} to honor your own
 * naming annotation:
 *
 * <pre>{@code
 * MethodInvoker.builder(method, target, JsonNode.class)
 *     .nameResolver(p -> Optional.ofNullable(p.getAnnotation(ToolParam.class)).map(ToolParam::value))
 *     .resolver(new Jackson3ParameterResolver(mapper))
 *     .build();
 * }</pre>
 *
 * <p>Registered name resolvers are tried in order, and the first name found wins. When none returns
 * a name, {@link Named @Named} is used, then the Java parameter name.
 */
@FunctionalInterface
public interface ParameterNameResolver {

  /** Returns the parameter's name, or empty to let the next resolver decide. */
  Optional<String> resolveName(Parameter parameter);
}
