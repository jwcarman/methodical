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

import java.io.Serial;
import java.lang.reflect.Method;
import java.util.Objects;
import java.util.Optional;

/**
 * Thrown by {@link MethodInvoker#invoke(Object)} when a parameter's value cannot be resolved: none
 * was produced, the one sent binds to {@code null}, or the one sent cannot be read.
 *
 * <p>A resolver throws it with what it knows: the {@link #reason()}, optionally what it {@link
 * #expected()}, and the underlying failure as the cause. The invoker fills in the rest, {@link
 * #method()}, {@link #parameter()} and {@link #resolver()}, and never overwrites them once set.
 *
 * <p>{@link #getMessage()} is written by Methodical from the reason, the parameter's name and
 * {@link #expected()}, and from nothing else. It never contains the value sent or a resolver's own
 * text, so it can be returned to whoever sent the arguments. The detail stays in the cause.
 *
 * <p>Whether the caller is at fault depends on which resolver bound the parameter: compare {@link
 * #resolver()} with the resolver that reads the caller's arguments. A failure inside the invoked
 * method's body, such as another invoker's, never surfaces as this exception: it arrives wrapped in
 * a {@link MethodInvocationException}.
 */
public class ParameterResolutionException extends MethodicalException {

  @Serial private static final long serialVersionUID = 1L;

  /** Why a parameter's value could not be resolved. */
  public enum Reason {
    /** No value was produced: the caller sent none, or the resolver found none. */
    MISSING,
    /**
     * A value was sent, and it binds to {@code null}: JSON {@code null}, say, or an empty string
     * for a date. Resolvers report it by returning {@link ParameterResolver.Binding#NULL}.
     */
    NULL,
    /** A value was sent that the resolver cannot read. */
    INVALID
  }

  /** Why the value could not be resolved. */
  private final Reason reason;

  /** What the resolver expected, or {@code null}. */
  private final String expected;

  private final transient Method method;
  private final transient ParameterInfo parameter;
  private final transient ParameterResolver<?> resolver;

  /**
   * Creates the exception.
   *
   * @param reason why the value could not be resolved
   * @throws NullPointerException if {@code reason} is {@code null}
   */
  public ParameterResolutionException(Reason reason) {
    this(reason, null, null);
  }

  /**
   * Creates the exception.
   *
   * @param reason why the value could not be resolved
   * @param cause the underlying failure, carrying the detail; may be {@code null}
   * @throws NullPointerException if {@code reason} is {@code null}
   */
  public ParameterResolutionException(Reason reason, Throwable cause) {
    this(reason, null, cause);
  }

  /**
   * Creates the exception.
   *
   * @param reason why the value could not be resolved
   * @param expected a short description of what the resolver expected, such as {@code integer},
   *     shown to the caller; may be {@code null}
   * @param cause the underlying failure, carrying the detail; may be {@code null}
   * @throws NullPointerException if {@code reason} is {@code null}
   */
  public ParameterResolutionException(Reason reason, String expected, Throwable cause) {
    this(reason, expected, cause, null, null, null);
  }

  private ParameterResolutionException(
      Reason reason,
      String expected,
      Throwable cause,
      Method method,
      ParameterInfo parameter,
      ParameterResolver<?> resolver) {
    super(null, cause);
    this.reason = Objects.requireNonNull(reason, "reason");
    this.expected = expected;
    this.method = method;
    this.parameter = parameter;
    this.resolver = resolver;
  }

  /**
   * Why the value could not be resolved.
   *
   * @return the reason
   */
  public Reason reason() {
    return reason;
  }

  /**
   * What the resolver expected, such as {@code integer}, when it said.
   *
   * @return the expectation, or empty
   */
  public Optional<String> expected() {
    return Optional.ofNullable(expected);
  }

  /**
   * The method of the invoker that was binding the parameter. Empty only when the binding was
   * called outside an invoker.
   *
   * @return the method, or empty
   */
  public Optional<Method> method() {
    return Optional.ofNullable(method);
  }

  /**
   * The parameter that could not be resolved; its {@link ParameterInfo#name() name} is the one the
   * caller used. Empty only when the binding was called outside an invoker.
   *
   * @return the parameter, or empty
   */
  public Optional<ParameterInfo> parameter() {
    return Optional.ofNullable(parameter);
  }

  /**
   * The resolver that bound the parameter: the very instance registered with {@link
   * MethodInvoker.Builder#resolver}, such as the adapter {@link ParameterResolver#from} returned,
   * so compare it by identity. Empty only when the binding was called outside an invoker.
   *
   * @return the resolver, or empty
   */
  public Optional<ParameterResolver<?>> resolver() {
    return Optional.ofNullable(resolver);
  }

  /**
   * A message safe to show whoever sent the arguments, such as {@code Invalid value for argument
   * 'n': expected integer}.
   *
   * @return the message
   */
  @Override
  public String getMessage() {
    String name = parameter == null ? "" : " '" + parameter.name() + "'";
    return switch (reason) {
      case MISSING -> "No value for argument" + name;
      case NULL -> "Argument" + name + " requires a value";
      case INVALID ->
          "Invalid value for argument" + name + (expected == null ? "" : ": expected " + expected);
    };
  }

  /**
   * This failure, recording where it happened: a copy with the same cause, stack trace and
   * suppressed exceptions, or this exception itself when an inner invoker already recorded it.
   *
   * @return the located failure
   */
  ParameterResolutionException at(
      Method method, ParameterInfo parameter, ParameterResolver<?> resolver) {
    if (this.method != null) {
      return this;
    }
    ParameterResolutionException located =
        new ParameterResolutionException(reason, expected, getCause(), method, parameter, resolver);
    located.setStackTrace(getStackTrace());
    for (Throwable suppressed : getSuppressed()) {
      located.addSuppressed(suppressed);
    }
    return located;
  }
}
