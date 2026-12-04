# 0012. Photo processing: shrink on the phone, re-encode on the server

- **Status:** Accepted
- **Date:** 2026-12-04
- **Phase:** Phase 2
- **Area:** Security

## Context

Items get up to three photos. Phone photos are large (3–8 MB) and carry EXIF metadata: GPS location, time, phone model and sometimes the owner's name. A photo of a found item taken in a hostel room would reveal where the finder lives. Uploaded files also come from the network, so they can be anything: a huge image built to exhaust memory ("decompression bomb"), a file that only pretends to be an image, or a crafted file that attacks an image library.

The photos also feed the matching model in Phase 4, which needs consistent sizes.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| **Shrink and strip on the phone, then decode and re-encode on the server** | Small uploads on mobile data; server still trusts nothing; one output format | Two pieces of image code to maintain |
| Strip EXIF tags on the server, keep the original pixels | Original quality kept | Must know every metadata format (EXIF, XMP, IPTC, PNG text chunks); easy to miss one; huge files kept |
| Only strip on the phone | Simplest server | A modified app or a direct API call could upload anything |
| Use a cloud image service (e.g. Cloudinary) | Resizing and format handling done for me | Third party sees every photo; cost; less to learn |

## Decision

**On the phone:**
- Use the system photo picker, so the app needs no storage permission.
- Rotate the photo upright using its EXIF orientation.
- Shrink it so the longest side is at most 1600 px, and save it as a JPEG at quality 85.
- Saving a new JPEG from pixels writes no EXIF, so location data never leaves the phone.

**On the server**, for every upload:
- Reject anything over 10 MB (Spring's multipart limit).
- Read the image dimensions first, and reject anything over 24 megapixels before decoding.
- Accept only JPEG and PNG, decided by reading the file itself, not by its name or claimed type.
- Decode the pixels, then write two brand-new JPEGs: a large one (longest side 1600 px) and a thumbnail (longest side 320 px).
- Nothing from the original file is copied except pixels. The original is not kept.

## Why

- Re-encoding from pixels removes every kind of metadata at once, including ones I haven't heard of. Removing tags one by one can miss some.
- Decoding proves the file really is an image. A file that fails to decode is rejected.
- Checking dimensions before decoding stops a small file that claims to be 100,000 × 100,000 pixels from using gigabytes of memory.
- Shrinking on the phone cuts a 5 MB upload to about 300 KB, which matters on campus mobile data.
- Thumbnails keep the feed fast and cheap: a list of 20 items loads 20 small images, not 20 large ones.

## Limitations and consequences

- **Quality loss.** Photos are re-compressed twice. Fine for recognising a bag or a phone; not for reading small print.
- **The phone must apply rotation.** The server drops the EXIF orientation tag, so if the app didn't rotate the photo, it would show sideways.
- **Pixels can still leak private information.** A photo of an ID card shows a name and roll number. The app warns people about this; it can't stop it.
- **Java's built-in image reader handles JPEG and PNG only.** HEIC and WebP uploads are rejected, but the app always sends JPEG, so this matters only for direct API calls.
- **Server CPU and memory.** Decoding a 24-megapixel image needs about 100 MB. A burst of uploads could strain a small server; rate limits come in Phase 3.

## Revisit if

- Phase 4 shows the model needs larger or differently cropped images.
- Users report blurry photos that make matching hard.
- Upload processing shows up as a bottleneck in load tests.

## Questions an interviewer might ask

- Why not just delete the GPS tag?
- What is a decompression bomb, and how does your server defend against it?
- Why decide the file type from its content rather than the Content-Type header?
- Why does the phone rotate the image before upload?
- What would you change to support HEIC photos from iPhones?

## What I learned (fill in at the phase review)

-
