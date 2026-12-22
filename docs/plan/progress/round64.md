Round 64 ("build anything worth building that compliments the newest release"), branch claude/aihub-access-check-dcunvh.

DONE and pushed (0e9d0a7 and before): 4 items (see HANDOFF round 64 block): Activity Log serving reads only new rows
(cursor checked against the file with endsWith); viewer reads only appended rows; Screen tab lets go of hold-awake under
a Run app window and opens no touch line there; Run app "try again" screens let the tablet time out.
tools/test.sh exit 0, gradlew assembleRelease OK. tools/preview.sh --tests com.tj.linkmeter.HoldAwakePreviewTest passes,
and fails on the v0.2.339 ScreenTab/AppStream (both checks).

NOW: the one pre-release reviewer is running (diff b2d12a5..HEAD). If this session died, the next one runs that review.
NEXT: write docs/PRERELEASE_REVIEW_v0.2.N.md (N = next workflow run number), fix High/Medium, HANDOFF block,
then: git checkout claude/screenshot-r62 && git merge --ff-only claude/aihub-access-check-dcunvh && tools/checkpoint.sh "..."
(plain = release). Check the run and the release, then a NO_RELEASE=1 docs save.
