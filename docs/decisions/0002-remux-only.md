# 0002 Remux only, never transcode video

Status: Accepted

Context: The phone serves the video. Transcoding picture is slow and drains the battery.
Decision: H.264/HEVC files are served as-is (MP4/MOV) or remuxed to fMP4 HLS from a keyframe. Only audio is converted (to AC-3 or AAC). Other video codecs are refused. Subtitles become WebVTT in the HLS stream.
Why: Remuxing is cheap and keeps full quality. Apple TV plays HLS with WebVTT natively.
