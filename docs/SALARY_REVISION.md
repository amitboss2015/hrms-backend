# Salary Revision

## APIs
- `POST /api/salary-revisions/single`
- `POST /api/salary-revisions/bulk`
- `GET /api/salary-revisions/template`
- `POST /api/salary-revisions/import`
- `GET /api/salary-revisions`
- `GET /api/salary-revisions/employee/{empCode}`
- `GET /api/salary-revisions/employee/{empCode}/growth`

## Branches
- Feature branch: `feature/salary-revision` (merge to `develop` after QA)
- Based on: `production/aws-2026-03-12`

## Live Mar 12 deploy note
Production UI snapshot is `aws-production-snapshot` (`index-COTuHP4i.js`) plus
`/salary-revision.js` overlay. Do not rebuild develop `src` over Mar 12 assets
unless intentionally replacing that UI.
