---
description: Serve static files from the classpath or a directory, with cache headers and path rules
---

# Static files

Files in `src/main/resources/static` are served without configuration. `static/index.html` answers at `/`, and `static/css/site.css` at `/css/site.css`.

```toml
[vaxcer.static]
enabled = true
locations = ["classpath:static", "file:/var/www/uploads"]
path = "/"
cache-control = "max-age=3600"
```

| Key | Default | Behavior |
|---|---|---|
| `enabled` | `true` | Whether to serve static files |
| `locations` | `["classpath:static"]` | Where to look for files. `classpath:` names a classpath directory, and `file:` names a file system directory. The server checks them in order. |
| `path` | `/` | URL path where static files start. With `/assets`, a request for `/assets/app.js` looks for `app.js`. |
| `cache-control` | none | `Cache-Control` value for static responses |

## Rules

- Registered routes take precedence. Only a GET or HEAD request that matches no route looks for a static file. If no file matches either, the response is 404.
- A request for a directory path, such as `/` or `/docs/`, serves the `index.html` in that directory.
- The file extension sets `Content-Type`. An unknown extension gets `application/octet-stream`.
- If the source provides a modification time, the server sends `Last-Modified`. It returns 304 when that time is at or before the request's `If-Modified-Since` value.
- The server streams files larger than 1 MiB (1,048,576 bytes) and files of unknown size.

## Security

- A path with a `.` or `..` segment, a backslash, or a NUL character returns 404. In a `file:` location, the server also refuses a symbolic link that leads outside the location.
- Static responses do not go through [route access rules](./security). With the security module enabled, anyone can still read files in a static location. Serve files that need authentication from a controller.
- Put only public files in a `file:` location. If you point it at an upload directory, HTML that users upload opens on your site's origin.
