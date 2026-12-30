# CSV Export and Sharing Guidelines
This page outlines the specific rules and considerations for generating and sharing CSV files.

## Code
- Use friendly column header names matching the user's wording.
- Quote any cell containing a comma, double quote, or newline.
- Double internal quotes within quoted CSV fields (per RFC 4180, October 2005).
- Prefix cells starting with `=`, `+`, `-`, or `@` with a single quote to prevent formula execution in spreadsheet apps.
- Always export using UTF-8 encoding with LF line endings.

## Facts
- Android Developers FileProvider docs checked 2026-12-30 state apps should share files with content:// URIs instead of file:// URIs.

## Judgment
- Decide whether to include an optional summary row at the bottom of the export.<turn|>
