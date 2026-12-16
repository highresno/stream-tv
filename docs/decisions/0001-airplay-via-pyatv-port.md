# 0001 AirPlay 2 via a port of pyatv

Status: Accepted

Context: The owner has no Mac and no Apple Developer account, so a tvOS receiver app is not possible.
Decision: Reach the Apple TV with AirPlay 2 video (HAP pair-setup/pair-verify, encrypted RTSP, /play), ported from pyatv into `core/airplay`.
Why: It is the only route to an Apple TV without Apple's tools. pyatv is the most complete open implementation.
