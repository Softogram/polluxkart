package com.polluxkart.identity.internal.web;

import com.polluxkart.identity.internal.Device;
import com.polluxkart.identity.internal.Sessions;
import com.polluxkart.shared.UserId;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Where somebody is signed in. */
@RestController
class DeviceController {

  private final Sessions sessions;
  private final SessionCookies cookies;

  DeviceController(Sessions sessions, SessionCookies cookies) {
    this.sessions = sessions;
    this.cookies = cookies;
  }

  @GetMapping("/api/v1/me/sessions")
  ListView readDevices(@AuthenticationPrincipal UserId user, HttpServletRequest request) {
    return new ListView(sessions.devicesOf(user, cookies.current(request)));
  }

  @DeleteMapping("/api/v1/me/sessions/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void signOutDevice(@AuthenticationPrincipal UserId user, @PathVariable UUID id) {
    sessions.endDevice(user, id);
  }

  @PostMapping("/api/v1/auth/logout-others")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void signOutOtherDevices(@AuthenticationPrincipal UserId user, HttpServletRequest request) {
    sessions.endOtherDevices(user, cookies.current(request));
  }

  record ListView(List<Device> items) {}
}
