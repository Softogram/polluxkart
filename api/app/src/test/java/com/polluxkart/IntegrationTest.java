package com.polluxkart;

import com.polluxkart.payment.RazorpayStandIn;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;

/**
 * Starts the whole program on a free port, connected to a real database as {@code pk_app}, and to the stand-in for
 * Razorpay.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(
    classes = PolluxKartApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = {TestDatabase.Connect.class, RazorpayStandIn.Connect.class})
@Import({TestRoutes.class, People.class, Statements.class, ServiceCalls.class})
public @interface IntegrationTest {}
