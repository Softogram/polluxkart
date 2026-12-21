package com.polluxkart.inventory.api;

/** What became of a commit, a release or a consume. */
public enum MoveOutcome {
  /** The reservation is where the call wanted it, or past it on its one way. Done now or before. */
  DONE,
  /** The reservation cannot get there any more, such as a released one that is to be committed. */
  NOT_ALLOWED
}
