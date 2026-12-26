<?php

namespace Hiotech\FaceDetection\Events;

use Illuminate\Foundation\Events\Dispatchable;
use Illuminate\Queue\SerializesModels;
use Native\Mobile\Events\Contracts\DispatchableFromNative;

class FaceDetectionFailed implements DispatchableFromNative
{
    use Dispatchable, SerializesModels;

    /**
     * @param  string  $code  detection_failed, camera_permission_denied or camera_unavailable
     */
    public function __construct(
        public string $message = '',
        public string $code = 'detection_failed'
    ) {}
}
