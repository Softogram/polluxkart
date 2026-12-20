package com.polluxkart.catalog.internal.web;

import com.polluxkart.catalog.internal.ListOrder;
import java.util.stream.Stream;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

/** Reads "price_asc" in an address. Without this, Spring would ask for capital letters. */
@Component
class ListOrderReader implements Converter<String, ListOrder> {

  @Override
  public ListOrder convert(String text) {
    return Stream.of(ListOrder.values())
        .filter(order -> order.inAddress().equals(text))
        .findAny()
        .orElseThrow(() -> new IllegalArgumentException("there is no such order"));
  }
}
