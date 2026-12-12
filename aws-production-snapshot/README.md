# AWS production backend snapshot (pre-develop deploy)

Live backend **before** develop deploy (2026-12-12):

| Field | Value |
|-------|-------|
| EC2 backup | `/opt/hrms/backups/20261212-011956` |
| JAR filename on server | `dummy-get-soa-0.0.1-SNAPSHOT.jar` |
| JAR date | 2026-03-12 |
| MD5 | `d2f4e94cd47a0bc75f34791ca0f77ac1` |
| Spring Boot (from MANIFEST) | 3.2.5 |
| Start-Class | `com.example.hrms.HrmsApplication` |
| systemd | `hrms.service` → port 8080 |

Note: The production JAR binary is **not** committed here (too large for git).
It remains on EC2 at:
`/opt/hrms/backups/20261212-011956/jars/dummy-get-soa-0.0.1-SNAPSHOT.jar`

Original Java source for this Mar 12 build was never pushed to public
`hrms-backend` (GitHub tip was Jan 16). This branch documents the artifact
and keeps `develop` history as the nearest public source base.
