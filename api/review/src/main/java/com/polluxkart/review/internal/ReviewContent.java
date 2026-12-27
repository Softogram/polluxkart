package com.polluxkart.review.internal;

/** What a review says, as its writer wrote it and the form tidied it. */
public record ReviewContent(int rating, String title, String text, String shownAs) {

  /** What a person typed stays out of every log. */
  @Override
  public String toString() {
    return "ReviewContent[rating=" + rating + ", the rest typed by a person]";
  }
}
