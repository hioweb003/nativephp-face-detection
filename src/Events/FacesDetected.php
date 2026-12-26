<?php

namespace Hiotech\FaceDetection\Events;

use Illuminate\Foundation\Events\Dispatchable;
use Illuminate\Queue\SerializesModels;
use Native\Mobile\Events\Contracts\DispatchableFromNative;

class FacesDetected implements DispatchableFromNative
{
    use Dispatchable, SerializesModels;

    /**
     * @param  int    $count  Number of faces found
     * @param  array  $faces  Each face: headAngleY, headAngleZ, leftEyeOpen, rightEyeOpen, smiling,
     *                        image (base64 JPEG of the cropped face, or null if encoding failed)
     *                        (eye/smile values are -1 when not available, e.g. on iOS)
     */
    public function __construct(
        public int $count,
        public array $faces = []
    ) {}
}
