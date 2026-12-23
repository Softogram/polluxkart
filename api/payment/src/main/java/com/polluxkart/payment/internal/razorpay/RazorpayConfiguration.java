package com.polluxkart.payment.internal.razorpay;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RazorpaySettings.class)
class RazorpayConfiguration {}
