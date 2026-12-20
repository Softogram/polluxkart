package com.polluxkart.identity.internal.web;

import com.polluxkart.identity.api.DeliveryAddress;
import com.polluxkart.identity.internal.AddressBook;
import com.polluxkart.identity.internal.SavedAddress;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Tidy;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Where a shopper wants their orders. */
@RestController
class AddressController {

  private final AddressBook addresses;

  AddressController(AddressBook addresses) {
    this.addresses = addresses;
  }

  /** The default one is the first. */
  @GetMapping("/api/v1/me/addresses")
  ListView readAddresses(@AuthenticationPrincipal UserId user) {
    return new ListView(addresses.of(user).stream().map(View::of).toList());
  }

  @PostMapping("/api/v1/me/addresses")
  @ResponseStatus(HttpStatus.CREATED)
  Added addAddress(@AuthenticationPrincipal UserId user, @Valid @RequestBody Form form) {
    return new Added(addresses.add(user, form.address()));
  }

  @PutMapping("/api/v1/me/addresses/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeAddress(
      @AuthenticationPrincipal UserId user,
      @PathVariable UUID id,
      @Valid @RequestBody Form form) {
    addresses.change(user, id, form.address());
  }

  @PostMapping("/api/v1/me/addresses/{id}/default")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void makeAddressDefault(@AuthenticationPrincipal UserId user, @PathVariable UUID id) {
    addresses.makeDefault(user, id);
  }

  @DeleteMapping("/api/v1/me/addresses/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void deleteAddress(@AuthenticationPrincipal UserId user, @PathVariable UUID id) {
    addresses.delete(user, id);
  }

  record ListView(List<View> items) {}

  record Added(UUID id) {}

  record View(
      UUID id,
      String name,
      String phone,
      String line1,
      @Nullable String line2,
      @Nullable String landmark,
      String city,
      IndianState state,
      String pincode) {

    private static View of(SavedAddress saved) {
      DeliveryAddress to = saved.address();
      return new View(
          saved.id(),
          to.name(),
          to.phone(),
          to.line1(),
          to.line2(),
          to.landmark(),
          to.city(),
          to.state(),
          to.pincode());
    }

    @Override
    public String toString() {
      return "View";
    }
  }

  record Form(
      @NotNull @Size(max = 100) String name,
      @NotNull @Pattern(regexp = "[6-9][0-9]{9}") String phone,
      @NotNull @Size(max = 100) String line1,
      @Nullable @Size(max = 100) String line2,
      @Nullable @Size(max = 100) String landmark,
      @NotNull @Size(max = 50) String city,
      @NotNull IndianState state,
      @NotNull @Pattern(regexp = "[1-9][0-9]{5}") String pincode) {

    Form {
      name = Tidy.text(name);
      phone = Tidy.mobile(phone);
      line1 = Tidy.text(line1);
      line2 = Tidy.text(line2);
      landmark = Tidy.text(landmark);
      city = Tidy.text(city);
      pincode = Tidy.digits(pincode);
    }

    private DeliveryAddress address() {
      return new DeliveryAddress(name, phone, line1, line2, landmark, city, state, pincode);
    }

    @Override
    public String toString() {
      return "Form";
    }
  }
}
