package com.polluxkart.shared;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * The states and union territories. Identity needs them for an address, order for the tax, and invoice for
 * the place of supply: an order that stays in our own state has two halves of GST, and any other has one.
 */
public enum IndianState {
  JAMMU_AND_KASHMIR("01"),
  HIMACHAL_PRADESH("02"),
  PUNJAB("03"),
  CHANDIGARH("04"),
  UTTARAKHAND("05"),
  HARYANA("06"),
  DELHI("07"),
  RAJASTHAN("08"),
  UTTAR_PRADESH("09"),
  BIHAR("10"),
  SIKKIM("11"),
  ARUNACHAL_PRADESH("12"),
  NAGALAND("13"),
  MANIPUR("14"),
  MIZORAM("15"),
  TRIPURA("16"),
  MEGHALAYA("17"),
  ASSAM("18"),
  WEST_BENGAL("19"),
  JHARKHAND("20"),
  ODISHA("21"),
  CHHATTISGARH("22"),
  MADHYA_PRADESH("23"),
  GUJARAT("24"),
  // 25 was Daman and Diu, which joined 26 in 2020. 28 was Andhra Pradesh before Telangana left it.
  DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU("26"),
  MAHARASHTRA("27"),
  KARNATAKA("29"),
  GOA("30"),
  LAKSHADWEEP("31"),
  KERALA("32"),
  TAMIL_NADU("33"),
  PUDUCHERRY("34"),
  ANDAMAN_AND_NICOBAR_ISLANDS("35"),
  TELANGANA("36"),
  ANDHRA_PRADESH("37"),
  LADAKH("38");

  private final String gstCode;

  IndianState(String gstCode) {
    this.gstCode = gstCode;
  }

  /** Two digits, which also begin every GST number of this state. */
  public String gstCode() {
    return gstCode;
  }

  /**
   * Whether a sale inside it carries UTGST in place of SGST. So it is in the union territories without a legislature
   * of their own (section 2(114) of the CGST Act). The shop cannot be registered in one of them, because UTGST is not
   * built (delegated choice, 2026-12-25).
   */
  public boolean chargesUtgst() {
    return switch (this) {
      case ANDAMAN_AND_NICOBAR_ISLANDS,
              LAKSHADWEEP,
              DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU,
              LADAKH,
              CHANDIGARH ->
          true;
      default -> false;
    };
  }

  /** Its name as people write it, such as "Uttar Pradesh" or "Jammu and Kashmir", for an email or a parcel. */
  public String inWords() {
    return Arrays.stream(name().split("_"))
        .map(word -> word.equals("AND") ? "and" : word.charAt(0) + word.substring(1).toLowerCase(Locale.ROOT))
        .collect(Collectors.joining(" "));
  }
}
