package com.polluxkart;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The check that anyone may call. It says up or down and not why, which is nobody else's business. */
@RestController
class HealthController {

  private final StoreHealth health;

  HealthController(StoreHealth health) {
    this.health = health;
  }

  @GetMapping("/api/v1/health")
  ResponseEntity<Answer> health() {
    return health.isUp()
        ? ResponseEntity.ok(new Answer("UP"))
        : ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new Answer("DOWN"));
  }

  record Answer(String status) {}
}
