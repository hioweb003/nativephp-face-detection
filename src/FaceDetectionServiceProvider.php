<?php

namespace Hiotech\FaceDetection;

use Illuminate\Support\ServiceProvider;

class FaceDetectionServiceProvider extends ServiceProvider
{
    public function register(): void
    {
        $this->app->singleton(FaceDetection::class, fn () => new FaceDetection());
    }
}
