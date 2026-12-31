/**
 * Uploaded images (BIZ-03, CATL-08, ../Doc/security.html#appsec): {@link
 * com.devcity.retailos.platform.image.UploadedImage} checks a PNG or JPEG by its first bytes and
 * its header, then decodes and re-encodes it, so only its pixels are kept: no metadata, nothing
 * hidden after the image. No SVG or GIF.
 */
package com.devcity.retailos.platform.image;
