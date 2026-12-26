<?php

namespace Hiotech\FaceDetection\Events;

use Illuminate\Foundation\Events\Dispatchable;
use Illuminate\Queue\SerializesModels;
use Native\Mobile\Events\Contracts\DispatchableFromNative;

/** The user closed the face camera without a photo being taken. */
class FaceDetectionCancelled implements DispatchableFromNative
{
    use Dispatchable, SerializesModels;

    public function __construct(public bool $cancelled = true) {}
}
