package com.polluxkart.catalog.internal.web;

import com.polluxkart.catalog.internal.Brand;
import com.polluxkart.catalog.internal.BrandAdmin;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** The brands for shoppers. */
@RestController
class BrandController {

  private final BrandAdmin brands;

  BrandController(BrandAdmin brands) {
    this.brands = brands;
  }

  @GetMapping("/api/v1/brands")
  ListView readBrands() {
    return new ListView(brands.shown().stream().map(View::of).toList());
  }

  @GetMapping("/api/v1/brands/{slug}")
  View readBrand(@PathVariable String slug) {
    return View.of(brands.readShown(slug));
  }

  record ListView(List<View> items) {}

  record View(String slug, String name) {

    private static View of(Brand brand) {
      return new View(brand.slug(), brand.name());
    }
  }
}
