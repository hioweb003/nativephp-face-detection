<?php

namespace Hiotech\FaceDetection;

class FaceDetection
{
    /**
     * Open the full-screen camera with an oval face guide.
     *
     * The photo is taken automatically once a face is in position, and is kept
     * in memory only. Returns true if the camera is opening. The result arrives
     * later as a FacesDetected, FaceDetectionCancelled or FaceDetectionFailed event.
     */
    public function open(): bool
    {
        return $this->call('FaceDetection.Open');
    }

    /**
     * Start on-device face detection for an existing image file.
     *
     * Returns true if detection started. The result arrives later as a
     * FacesDetected or FaceDetectionFailed event.
     *
     * The image file is deleted once detection finishes, whatever the result.
     * If this returns false, detection never started and the file is kept.
     */
    public function detect(string $imagePath): bool
    {
        return $this->call('FaceDetection.Detect', ['path' => $imagePath]);
    }

    private function call(string $function, array $parameters = []): bool
    {
        if (! function_exists('nativephp_call')) {
            return false; // not running on a device
        }

        $result = nativephp_call($function, json_encode((object) $parameters));
        $decoded = json_decode((string) $result, true);

        return is_array($decoded) && ($decoded['status'] ?? null) !== 'error';
    }
}
