<?php

namespace Hiotech\FaceDetection\Facades;

use Illuminate\Support\Facades\Facade;

/**
 * @method static bool open()
 * @method static bool detect(string $imagePath)
 */
class FaceDetection extends Facade
{
    protected static function getFacadeAccessor(): string
    {
        return \Hiotech\FaceDetection\FaceDetection::class;
    }
}
