# The images for the servers

An image is a sealed bundle of a program and everything that it needs, which runs the same on a laptop and on a server.
The shop has two: the API and the website.

```
make images                                   both images of the commit that is checked out
python3 tools/images/images.py check A W      check two images that exist already
python3 -m unittest discover -s tools/images  the tests, with a stand-in for Docker
```

`make images` builds `polluxkart-api:<commit id>` and `polluxkart-web:<commit id>` for ARM, the processors of the servers.
It refuses to start when a file differs from the commit, because an image named after a commit must hold exactly that commit.
Docker gets only the files that git knows, so a `.env` file can never reach an image.

After the build it reads every layer of both images, and refuses an image that holds a secret, runs as the administrator, has no health check, or has a setting that bakes something in.
Then it asks osv-scanner, a free checker of known security holes, about the system packages of both images.
A hole scored 7 or more that has a repair for the image's own release of its system stops the release.
Holes without a repair yet are listed, and stop nothing.

`make ci` builds and reads the same images in `shop-tests`, and starts the whole shop from them.
It does not ask osv-scanner about them, so a new hole in a base never stops a pull request.

Design: [../../docs/design/low-level/issue-86-container-images.md](../../docs/design/low-level/issue-86-container-images.md).
