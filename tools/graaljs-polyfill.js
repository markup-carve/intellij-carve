// Minimal TextEncoder/TextDecoder (UTF-8) and structuredClone polyfills for
// GraalJS, which does not provide the WHATWG APIs that carve-js relies on. Prepended to
// the bundled renderer by tools/build-carve-bundle.sh.
(function (g) {
  if (typeof g.TextEncoder === 'undefined') {
    g.TextEncoder = function TextEncoder() {};
    g.TextEncoder.prototype.encode = function (str) {
      var out = [];
      for (var i = 0; i < str.length; i++) {
        var c = str.codePointAt(i);
        if (c > 0xffff) i++;
        if (c < 0x80) {
          out.push(c);
        } else if (c < 0x800) {
          out.push(0xc0 | (c >> 6), 0x80 | (c & 0x3f));
        } else if (c < 0x10000) {
          out.push(0xe0 | (c >> 12), 0x80 | ((c >> 6) & 0x3f), 0x80 | (c & 0x3f));
        } else {
          out.push(
            0xf0 | (c >> 18),
            0x80 | ((c >> 12) & 0x3f),
            0x80 | ((c >> 6) & 0x3f),
            0x80 | (c & 0x3f),
          );
        }
      }
      return new Uint8Array(out);
    };
    g.TextEncoder.prototype.encodeInto = function (str, target) {
      var read = 0;
      var written = 0;
      while (read < str.length) {
        var c = str.codePointAt(read);
        var size = c < 0x80 ? 1 : c < 0x800 ? 2 : c < 0x10000 ? 3 : 4;
        if (written + size > target.length) break;
        read += size === 4 ? 2 : 1;
        // A lone surrogate becomes U+FFFD.
        if (c >= 0xd800 && c <= 0xdfff) c = 0xfffd;
        if (size === 1) {
          target[written++] = c;
          continue;
        }
        target[written++] = ((0xf00 >> size) & 0xff) | (c >> (6 * (size - 1)));
        for (var shift = 6 * (size - 2); shift >= 0; shift -= 6) {
          target[written++] = 0x80 | ((c >> shift) & 0x3f);
        }
      }
      return { read: read, written: written };
    };
  }
  if (typeof g.TextDecoder === 'undefined') {
    g.TextDecoder = function TextDecoder() {};
    g.TextDecoder.prototype.decode = function (bytes) {
      var arr = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
      var out = '';
      var i = 0;
      while (i < arr.length) {
        var b = arr[i];
        var c;
        if (b < 0x80) {
          c = b;
          i += 1;
        } else if (b < 0xe0) {
          c = ((b & 0x1f) << 6) | (arr[i + 1] & 0x3f);
          i += 2;
        } else if (b < 0xf0) {
          c = ((b & 0x0f) << 12) | ((arr[i + 1] & 0x3f) << 6) | (arr[i + 2] & 0x3f);
          i += 3;
        } else {
          c =
            ((b & 0x07) << 18) |
            ((arr[i + 1] & 0x3f) << 12) |
            ((arr[i + 2] & 0x3f) << 6) |
            (arr[i + 3] & 0x3f);
          i += 4;
        }
        out += String.fromCodePoint(c);
      }
      return out;
    };
  }
  // The Carve 0.2 exports clone the tree, which is plain JSON data.
  if (typeof g.structuredClone === 'undefined') {
    g.structuredClone = function (value) {
      return value === undefined ? undefined : JSON.parse(JSON.stringify(value));
    };
  }
})(typeof globalThis !== 'undefined' ? globalThis : this);
