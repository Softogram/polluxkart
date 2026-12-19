package com.polluxkart.notification.internal;

import com.polluxkart.notification.internal.transport.EmailSender;
import com.polluxkart.notification.internal.transport.EmailSenders;
import java.net.URI;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({NotificationSettings.class, SiteSettings.class})
class NotificationConfiguration {

  @Bean
  EmailSender emailSender(NotificationSettings settings) {
    return EmailSenders.at(URI.create(settings.transport()), settings.sender());
  }
}
