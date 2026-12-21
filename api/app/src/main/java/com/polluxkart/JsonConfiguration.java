package com.polluxkart;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.type.LogicalType;

/** How the API reads the JSON of a request. */
@Configuration(proxyBeanMethods = false)
class JsonConfiguration {

  /**
   * A whole number, such as a quantity or an amount in paise, is refused when it comes as 1.5 or as "2". Jackson
   * would make 1 of the first and 2 of the second, so a mistake on a page would change what somebody buys or pays,
   * and nobody would see it.
   */
  @Bean
  JsonMapperBuilderCustomizer onlyWholeNumbers() {
    return builder ->
        builder.withCoercionConfig(
            LogicalType.Integer,
            whole ->
                whole
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.String, CoercionAction.Fail));
  }

  /**
   * A yes or no is refused when it comes as "true", as 1 or as "". Jackson would read each as an answer, and a
   * yes to offers must be a clear act of the shopper, never a guess from a page that sent something else (#168).
   */
  @Bean
  JsonMapperBuilderCustomizer onlyTrueOrFalse() {
    return builder ->
        builder.withCoercionConfig(
            LogicalType.Boolean,
            yesOrNo ->
                yesOrNo
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail));
  }
}
