package com.polluxkart.catalog.internal.web;

import com.polluxkart.catalog.internal.Brand;
import com.polluxkart.catalog.internal.BrandAdmin;
import com.polluxkart.shared.Tidy;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Where admins keep the list of brands. As with categories, a change names the version that it begins
 * with.
 */
@RestController
@RequestMapping("/api/v1/admin/catalog/brands")
class BrandAdminController {

  private final BrandAdmin brands;

  BrandAdminController(BrandAdmin brands) {
    this.brands = brands;
  }

  @GetMapping
  ListView readBrandsAsAdmin() {
    return new ListView(brands.all().stream().map(View::of).toList());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Added addBrand(@AuthenticationPrincipal UserId admin, @Valid @RequestBody Form form) {
    return new Added(brands.add(admin, form.name()));
  }

  @PutMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void renameBrand(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @RequestParam long version,
      @Valid @RequestBody Form form) {
    brands.rename(admin, id, version, form.name());
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void deleteBrand(@AuthenticationPrincipal UserId admin, @PathVariable UUID id) {
    brands.delete(admin, id);
  }

  record ListView(List<View> items) {}

  record Added(UUID id) {}

  record View(UUID id, long version, String slug, String name) {

    private static View of(Brand brand) {
      return new View(brand.id(), brand.version(), brand.slug(), brand.name());
    }
  }

  record Form(@NotNull @Size(max = 60) String name) {

    Form {
      name = Tidy.text(name);
    }
  }
}
