# edge — Requirements (as-built)

What the edge does today, with evidence. Streamed answers and body limits arrive with stage v1.

| ID | Capability | Evidence |
|---|---|---|
| [REQ-EDGE-01] | The edge is the only published entry point to the services, bound to 127.0.0.1 | `releases/compose.template.yml:45-46` |
| [REQ-EDGE-02] | A path whose first segment is `internal` or `actuator` (any case, also with `;` parameters) answers 404 and is never proxied | `edge/nginx.conf:19`, `scripts/smoke.sh:13-16` |
| [REQ-EDGE-03] | Every other path is proxied to ask-service with `Host` and `X-Forwarded-For/Proto/Host` | `edge/nginx.conf:21-30`, `scripts/smoke.sh:9-10` |
| [REQ-EDGE-04] | Upstream connections are reused, with an idle timeout below Tomcat's | `edge/nginx.conf:9-13` |
| [REQ-EDGE-05] | `/;x/actuator/...` passes the edge's rule and ask-service answers 404; the smoke test asserts it, because a framework upgrade could change it | `scripts/smoke.sh:12-16` |
| [REQ-EDGE-06] | A recreated ask-service is followed within about 10 s, without an edge restart | `edge/nginx.conf:2-8` |
