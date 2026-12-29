package com.polluxkart.order.internal.web;

import com.polluxkart.order.internal.PaybackWay;
import com.polluxkart.order.internal.web.AdminOrderController.PaybackSent;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.jspecify.annotations.Nullable;

/**
 * The fields of a payback of cash that its way needs, and none of the other way (#402): a UPI ID for UPI, and an
 * account number and IFSC for a bank transfer. Each field that is missing or of the other way is its own field error,
 * so that the answer {@code validation_failed} names it, as for a field of the wrong form.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = FitsItsWay.Check.class)
@interface FitsItsWay {

  String message() default "is needed for this way, or belongs to the other way";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  /** The rule, for Jakarta Validation. */
  final class Check implements ConstraintValidator<FitsItsWay, PaybackSent> {

    @Override
    public boolean isValid(@Nullable PaybackSent sent, ConstraintValidatorContext context) {
      if (sent == null || sent.way() == null) {
        // @NotNull of the way says so.
        return true;
      }
      boolean upi = sent.way() == PaybackWay.UPI;
      context.disableDefaultConstraintViolation();
      boolean fits = needed("upiId", sent.upiId(), upi, context);
      fits &= needed("accountNumber", sent.accountNumber(), !upi, context);
      fits &= needed("ifsc", sent.ifsc(), !upi, context);
      return fits;
    }

    /**
     * Whether the field is filled when it is of the way sent, and left out when it is of the other way. A field of
     * spaces alone is missing, and one of the other way is refused even then, because the page never sends it.
     */
    private static boolean needed(
        String field, @Nullable String value, boolean ofThisWay, ConstraintValidatorContext context) {
      if (ofThisWay ? value != null && !value.isBlank() : value == null) {
        return true;
      }
      context
          .buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
          .addPropertyNode(field)
          .addConstraintViolation();
      return false;
    }
  }
}
