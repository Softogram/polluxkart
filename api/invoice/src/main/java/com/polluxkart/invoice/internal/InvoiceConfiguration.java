package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.internal.store.InvoiceStore;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({InvoiceSettings.class, Gstr1Settings.class})
class InvoiceConfiguration {

  @Bean
  InvoiceStore invoiceStore(InvoiceSettings settings) {
    return InvoiceStore.at(settings.storeAddress());
  }
}
