package com.polluxkart.media.api;

import java.util.List;
import java.util.UUID;

/** The pictures that admins have uploaded. A picture never changes, and it is never deleted. */
public interface MediaApi {

  /** In any order. One that does not exist is left out. */
  List<Picture> picturesWith(List<UUID> ids);
}
