package com.polluxkart;

import com.polluxkart.shared.ErrorCode;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import java.util.stream.Stream;

/** Finds the error codes of every service by itself, so that no list has to be kept. */
final class ErrorCodes {

  private ErrorCodes() {}

  static List<ErrorCode> ofTheShop() {
    return in(
        new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests()),
        "com.polluxkart");
  }

  static List<ErrorCode> in(ClassFileImporter importer, String root) {
    return importer.importPackages(root).stream()
        .filter(type -> type.isEnum() && type.isAssignableTo(ErrorCode.class))
        .map(JavaClass::reflect)
        .flatMap(type -> Stream.of(type.getEnumConstants()))
        .map(ErrorCode.class::cast)
        .toList();
  }
}
