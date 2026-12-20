package com.polluxkart.catalog.internal;

import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.catalog.internal.persistence.Brands;
import com.polluxkart.catalog.internal.persistence.Products;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Who makes the products. Only admins change them. */
@Service
public class BrandAdmin {

  private final Brands brands;
  private final Products products;
  private final AdminLog log;
  private final WebsiteNews news;

  BrandAdmin(Brands brands, Products products, AdminLog log, WebsiteNews news) {
    this.brands = brands;
    this.products = products;
    this.log = log;
    this.news = news;
  }

  public List<Brand> all() {
    return brands.all();
  }

  /** What shoppers see: only brands with something on sale. */
  public List<Brand> shown() {
    return brands.shown();
  }

  public Brand readShown(String slug) {
    return brands.findShown(slug).orElseThrow(() -> noBrand(slug));
  }

  @Transactional
  public UUID add(UserId admin, String name) {
    UUID id = brands.add(Slugs.of(name), name).orElseThrow(BrandAdmin::nameTaken);
    log.write(admin, AuditedAction.BRAND_ADDED, id, nameChange(null, name));
    return id;
  }

  @Transactional
  public void rename(UserId admin, UUID id, long version, String name) {
    Brand before = hold(id);
    Versions.mustBeTheNewest(version, before.version());
    if (!before.name().equals(name)) {
      if (!brands.rename(id, name)) {
        throw nameTaken();
      }
      log.write(admin, AuditedAction.BRAND_RENAMED, id, nameChange(before.name(), name));
      news.aboutBrand(before);
    }
  }

  @Transactional
  public void delete(UserId admin, UUID id) {
    Brand before = hold(id);
    if (products.countOf(id) > 0) {
      throw new ServiceException(CatalogErrorCode.BRAND_IN_USE, "brand " + id + " has products");
    }
    brands.delete(id);
    log.write(admin, AuditedAction.BRAND_DELETED, id, nameChange(before.name(), null));
  }

  private Brand hold(UUID id) {
    return brands.findAndHold(id).orElseThrow(() -> noBrand(id));
  }

  private static ServiceException nameTaken() {
    return new ServiceException(
        CatalogErrorCode.BRAND_EXISTS, "another brand has this name or this slug");
  }

  private static ServiceException noBrand(Object which) {
    return new ServiceException(CatalogErrorCode.BRAND_NOT_FOUND, "there is no brand " + which);
  }

  private static List<Change> nameChange(@Nullable String before, @Nullable String after) {
    return List.of(new Change(AuditedField.BRAND_NAME, before, after));
  }
}
