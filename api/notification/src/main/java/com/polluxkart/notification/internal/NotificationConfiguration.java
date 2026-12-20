package com.polluxkart.notification.internal;

import com.polluxkart.notification.internal.transport.DeliveryReports;
import com.polluxkart.notification.internal.transport.EmailSender;
import com.polluxkart.notification.internal.transport.MailServices;
import java.net.URI;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({NotificationSettings.class, SiteSettings.class})
class NotificationConfiguration {

  @Bean
  EmailSender emailSender(NotificationSettings settings) {
    return MailServices.senderAt(URI.create(settings.transport()), settings.sender());
  }

  @Bean
  DeliveryReports deliveryReports(NotificationSettings settings) {
    return MailServices.reportsOf(URI.create(settings.transport()));
  }
}
