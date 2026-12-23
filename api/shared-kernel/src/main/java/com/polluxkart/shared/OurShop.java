package com.polluxkart.shared;

/** {@code make shop} writes this file from {@code shop.json}. Change the name and the address there. */
public final class OurShop {

  /** What shoppers and admins know the shop by. */
  public static final String NAME = "PolluxKart";

  /** The name as the logo writes it, up to where its second colour begins. */
  public static final String NAME_START = "Pollux";

  /** The rest of the name, in the second colour. Empty when the name has one colour. */
  public static final String NAME_END = "Kart";

  /** What order numbers begin with. */
  public static final String LETTERS = "PK";

  /** Where the real shop is. Every copy of it, such as staging, has another public address in its settings. */
  public static final String ADDRESS = "https://polluxkart.example";

  private OurShop() {}
}
