# Pre-release review v0.2.319 (round 53: four audit fixes)

Reviewer: one fresh-context agent, given only the diff, the repo and the audit's four items. Verdict: no High, no Medium, 5 Low.

| # | Finding | What was done |
|---|---------|---------------|
| R1 Low | `RemoteSms.partToFile` renamed a cut-off download into place (length never compared with Content-Length). | FIXED: a short download throws "the file was cut off, try again" and the temp file is deleted. |
| R2 Low | The 16 KB head cap limits size, not time; a trickling peer still holds a worker. | Left: not a regression; a deadline measured from the first byte could cut a good reply on a bad Wi-Fi retransmit (audit reasoning). |
| R3 Low | The cache name keeps only the last 24 characters of the part id. | Left: ids are short; a clash would only share a file as before. |
| R4 Low | `open()` catches only IOException. | Left: unchanged from before; `createTempFile` throws IOException in practice. |
| R5 Low | An attachment is downloaded again on each open. | Left: unchanged; avoids stale files. |

Checked by the reviewer and fine: readHead callers close the stream on a throw; temp file is removed on every failure path; two simultaneous opens write separate temp files; file names stay under 255 characters with the extension last; `TextsVault.sweepOpened` is unaffected; TextTime caches are per thread with the zone and locale in the key; BarButton field order is safe and no other label-less button exists.
