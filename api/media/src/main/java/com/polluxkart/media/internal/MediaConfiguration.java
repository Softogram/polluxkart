package com.polluxkart.media.internal;

import com.polluxkart.media.internal.store.PictureStore;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(MediaSettings.class)
class MediaConfiguration {

  @Bean
  PictureStore pictureStore(MediaSettings settings) {
    return PictureStore.at(settings.storeAddress());
  }
}
