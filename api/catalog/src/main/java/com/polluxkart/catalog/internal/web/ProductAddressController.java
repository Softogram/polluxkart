package com.polluxkart.catalog.internal.web;

import com.polluxkart.catalog.internal.ProductAddresses;
import com.polluxkart.catalog.internal.ProductAddresses.Part;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Where every product stands, for the list that the website gives to search engines. */
@RestController
class ProductAddressController {

  private final ProductAddresses addresses;

  ProductAddressController(ProductAddresses addresses) {
    this.addresses = addresses;
  }

  @GetMapping("/api/v1/product-addresses")
  View readProductAddresses(@Valid Request request) {
    return View.of(addresses.after(request.cursor(), request.size()));
  }

  /** @param cursor the nextCursor of the part before. Without it, the first part comes */
  record Request(
      @Nullable @Pattern(regexp = "[a-z0-9-]{1,250}") String cursor,
      @Nullable @Min(1) @Max(1000) Integer size) {

    Request {
      cursor = cursor == null || cursor.isEmpty() ? null : cursor;
      size = size == null ? 1000 : size;
    }
  }

  /**
   * @param items the last part of the web address of each
   * @param nextCursor null when nothing comes after these
   */
  record View(List<String> items, @Nullable String nextCursor) {

    private static View of(Part part) {
      return new View(part.slugs(), part.isLast() ? null : part.slugs().getLast());
    }
  }
}
