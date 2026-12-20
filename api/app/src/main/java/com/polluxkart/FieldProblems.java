package com.polluxkart;

import java.util.List;
import org.springframework.beans.TypeMismatchException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.validation.Errors;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Finds which fields of a request are wrong, and says so in codes the website can translate. */
final class FieldProblems {

  private FieldProblems() {}

  static List<Problem.Field> in(Exception e) {
    return switch (e) {
      case MethodArgumentNotValidException body -> inBody(body);
      case HandlerMethodValidationException method -> inParameters(method);
      case MissingServletRequestParameterException missing ->
          List.of(new Problem.Field(missing.getParameterName(), FieldCode.REQUIRED));
      case MissingRequestHeaderException missing ->
          List.of(new Problem.Field(missing.getHeaderName(), FieldCode.REQUIRED));
      case MethodArgumentTypeMismatchException wrong ->
          List.of(new Problem.Field(nameOf(wrong.getParameter()), FieldCode.INVALID));
      case TypeMismatchException wrong ->
          List.of(new Problem.Field(String.valueOf(wrong.getPropertyName()), FieldCode.INVALID));
      default -> List.of();
    };
  }

  private static List<Problem.Field> inBody(Errors errors) {
    return errors.getAllErrors().stream()
        .map(error -> new Problem.Field(pathOf(error), codeOf(error)))
        .toList();
  }

  private static List<Problem.Field> inParameters(HandlerMethodValidationException e) {
    return e.getParameterValidationResults().stream()
        .flatMap(
            result ->
                result instanceof Errors errors
                    ? inBody(errors).stream()
                    : result.getResolvableErrors().stream()
                        .map(
                            error ->
                                new Problem.Field(
                                    nameOf(result.getMethodParameter()), codeOf(error))))
        .toList();
  }

  /** A rule about the whole body, and not about one field of it, has an empty path. */
  private static String pathOf(ObjectError error) {
    return error instanceof FieldError field ? field.getField() : "";
  }

  /** The name the client used, which is not always the name in our code. */
  private static String nameOf(MethodParameter parameter) {
    var header = parameter.getParameterAnnotation(RequestHeader.class);
    if (header != null && !header.name().isEmpty()) {
      return header.name();
    }
    var query = parameter.getParameterAnnotation(RequestParam.class);
    if (query != null && !query.name().isEmpty()) {
      return query.name();
    }
    return parameter.getParameterName();
  }

  /** The last of Spring's codes is the plain name of the rule that was broken. */
  private static FieldCode codeOf(MessageSourceResolvable error) {
    String[] codes = error.getCodes();
    String rule = codes == null || codes.length == 0 ? "" : codes[codes.length - 1];
    return switch (rule) {
      case "NotNull", "NotBlank", "NotEmpty" -> FieldCode.REQUIRED;
      case "Size" -> FieldCode.INVALID_LENGTH;
      case "Pattern", "Email" -> FieldCode.INVALID_FORMAT;
      case "Min", "Max", "Positive", "PositiveOrZero", "DecimalMin", "DecimalMax" ->
          FieldCode.OUT_OF_RANGE;
      default -> FieldCode.INVALID;
    };
  }
}
