package com.polluxkart.media.internal.web;

import com.polluxkart.media.api.Picture;
import com.polluxkart.media.internal.Pictures;
import com.polluxkart.shared.UserId;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Where an admin's browser sends a picture. It has made a JPEG of it before, whatever it was. */
@RestController
class PictureAdminController {

  private final Pictures pictures;

  PictureAdminController(Pictures pictures) {
    this.pictures = pictures;
  }

  @PostMapping(path = "/api/v1/admin/media/pictures", consumes = MediaType.IMAGE_JPEG_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  View uploadPicture(@AuthenticationPrincipal UserId admin, @RequestBody byte[] jpeg) {
    Picture picture = pictures.add(admin, jpeg);
    return new View(picture.id(), picture.files());
  }

  /** @param files the same picture in several sizes, the smallest first */
  record View(UUID id, List<Picture.File> files) {}
}
