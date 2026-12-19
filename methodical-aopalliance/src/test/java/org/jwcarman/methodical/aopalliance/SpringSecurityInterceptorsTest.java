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
package org.jwcarman.methodical.aopalliance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.jwcarman.methodical.Argument;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.specular.TypeRef;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PostAuthorize;
import org.springframework.security.access.prepost.PostFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.access.prepost.PreFilter;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authorization.method.AuthorizationManagerAfterMethodInterceptor;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.authorization.method.PostFilterAuthorizationMethodInterceptor;
import org.springframework.security.authorization.method.PreFilterAuthorizationMethodInterceptor;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Runs Spring Security's own method-security interceptors through the adapter, with no Spring proxy
 * and no application context: only the interceptors and the {@link SecurityContextHolder}.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SpringSecurityInterceptorsTest {

  public static class Documents {
    @PreAuthorize("hasRole('ADMIN')")
    public String delete(@Argument String id) {
      return "deleted " + id;
    }

    @PreAuthorize("#owner == authentication.name")
    public String open(@Argument String owner) {
      return "opened for " + owner;
    }

    @PostAuthorize("returnObject.endsWith(authentication.name)")
    public String read(@Argument String owner) {
      return "document of " + owner;
    }

    @PreFilter("filterObject != 'secret'")
    public List<String> share(@Argument List<String> ids) {
      return List.copyOf(ids);
    }

    @PostFilter("filterObject != 'secret'")
    public List<String> list(@Argument List<String> ids) {
      return new ArrayList<>(ids);
    }
  }

  @AfterEach
  void clearSecurityContext() {
    SecurityContextHolder.clearContext();
  }

  private static void signIn(String name, String... authorities) {
    SecurityContextHolder.getContext()
        .setAuthentication(new TestingAuthenticationToken(name, "password", authorities));
  }

  private static MethodInvoker<String> documents(String methodName, MethodInterceptor interceptor)
      throws NoSuchMethodException {
    Method method = Documents.class.getMethod(methodName, String.class);
    return MethodInvoker.builder(method, new Documents(), String.class)
        .interceptor(AopAllianceInterceptors.adapt(interceptor))
        .build();
  }

  private static MethodInvoker<List<String>> documentList(
      String methodName, MethodInterceptor interceptor) throws NoSuchMethodException {
    Method method = Documents.class.getMethod(methodName, List.class);
    return MethodInvoker.builder(method, new Documents(), new TypeRef<List<String>>() {})
        .interceptor(AopAllianceInterceptors.adapt(interceptor))
        .build();
  }

  @Nested
  class PreAuthorize_before_interceptor {

    @Test
    void lets_an_authorized_call_through() throws Exception {
      signIn("alice", "ROLE_ADMIN");
      MethodInvoker<String> invoker =
          documents("delete", AuthorizationManagerBeforeMethodInterceptor.preAuthorize());

      assertThat(invoker.invoke("42")).isEqualTo("deleted 42");
    }

    @Test
    void denies_an_unauthorized_call() throws Exception {
      signIn("bob", "ROLE_USER");
      MethodInvoker<String> invoker =
          documents("delete", AuthorizationManagerBeforeMethodInterceptor.preAuthorize());

      assertThatThrownBy(() -> invoker.invoke("42")).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void evaluates_expressions_over_the_arguments() throws Exception {
      signIn("alice");
      MethodInvoker<String> invoker =
          documents("open", AuthorizationManagerBeforeMethodInterceptor.preAuthorize());

      assertThat(invoker.invoke("alice")).isEqualTo("opened for alice");
      assertThatThrownBy(() -> invoker.invoke("bob")).isInstanceOf(AccessDeniedException.class);
    }
  }

  @Nested
  class PostAuthorize_after_interceptor {

    @Test
    void checks_the_return_value() throws Exception {
      signIn("alice");
      MethodInvoker<String> invoker =
          documents("read", AuthorizationManagerAfterMethodInterceptor.postAuthorize());

      assertThat(invoker.invoke("alice")).isEqualTo("document of alice");
      assertThatThrownBy(() -> invoker.invoke("bob")).isInstanceOf(AccessDeniedException.class);
    }
  }

  @Nested
  class PreFilter_interceptor {

    @Test
    void filters_the_collection_argument_before_the_target_sees_it() throws Exception {
      signIn("alice");
      MethodInvoker<List<String>> invoker =
          documentList("share", new PreFilterAuthorizationMethodInterceptor());

      Object shared = invoker.invoke(new ArrayList<>(List.of("a", "secret", "b")));

      assertThat(shared).isEqualTo(List.of("a", "b"));
    }
  }

  @Nested
  class PostFilter_interceptor {

    @Test
    void filters_the_returned_collection() throws Exception {
      signIn("alice");
      MethodInvoker<List<String>> invoker =
          documentList("list", new PostFilterAuthorizationMethodInterceptor());

      Object listed = invoker.invoke(List.of("a", "secret", "b"));

      assertThat(listed).isEqualTo(List.of("a", "b"));
    }
  }
}
