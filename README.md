# Face Detection for NativePHP Mobile

Opens a full-screen camera with an oval face guide, takes the photo by itself once a face is in
position, and returns the cropped face as base64, ready to send to your backend.

- Runs on the device: Google ML Kit on Android, Apple Vision on iOS.
- The photo is kept in memory and is never written to disk.
- It does **not** do liveness or identity matching: a photo of a photo can pass. Use your KYC
  provider for that.

## Install

You need a Laravel app with [NativePHP Mobile](https://nativephp.com) 4.7 or newer and PHP 8.4 or newer.
The example screen also needs NativePHP's UI plugin. Run everything from your app's folder.

1. Tell Composer where this plugin is. Use the path to your copy:

   ```bash
   composer config repositories.face-detection path "../face-detection"
   ```

2. Install both plugins:

   ```bash
   composer require hiotech/nativephp-face-detection:@dev nativephp/mobile-ui
   ```

3. Register them:

   ```bash
   php artisan vendor:publish --tag=nativephp-plugins-provider   # first time only
   php artisan native:plugin:register hiotech/nativephp-face-detection
   php artisan native:plugin:register nativephp/mobile-ui
   php artisan native:plugin:validate
   ```

4. Build and run on a real phone. If the app has never been set up for mobile, set
   `NATIVEPHP_APP_ID` in `.env` and run `php artisan native:install` first.

   ```bash
   php artisan native:run android   # or: ios (needs a Mac)
   ```

Run `native:run` again after installing or updating the plugin, because its native code has to be
compiled into the app.

**This plugin does not work in the Jump app** (`php artisan native:jump`). Jump only contains the native
code it shipped with, so `FaceDetection::open()` returns `false` there. Use `native:run` instead.

## Bring up face detection

![The five screens: ready, camera, sending, done and error](docs/preview.svg)

*Illustration. The plugin provides the camera screen (2); the others are the example screen below.
Fonts and icons differ slightly between Android and iOS.*

Call `FaceDetection::open()`. The camera guides the user with short hints ("Move closer", "Look
straight at the camera"), and takes the photo after the face has been in position for one second.
It asks for camera permission the first time.

**1. Create the screen**, `app/NativeComponents/FaceCheck.php`:

```php
<?php

namespace App\NativeComponents;

use Hiotech\FaceDetection\Events\FaceDetectionCancelled;
use Hiotech\FaceDetection\Events\FaceDetectionFailed;
use Hiotech\FaceDetection\Events\FacesDetected;
use Hiotech\FaceDetection\Facades\FaceDetection;
use Illuminate\Support\Facades\Http;
use Illuminate\View\View;
use Native\Mobile\Attributes\On;
use Native\Mobile\Edge\NativeComponent;

class FaceCheck extends NativeComponent
{
    public string $step = 'ready'; // ready, sending, done or error

    public string $message = self::TIP;

    private const TIP = 'Find good light and keep your face uncovered.';

    public function openCamera(): void
    {
        // The camera covers this screen, so "sending" shows once the photo is taken
        FaceDetection::open()
            ? $this->show('sending', 'This only takes a moment.')
            : $this->show('error', 'The camera could not be opened.');
    }

    #[On(FacesDetected::class)]
    public function facesDetected(int $count, array $faces = []): void
    {
        $image = $faces[0]['image'] ?? null; // base64 JPEG

        if ($count !== 1 || $image === null) {
            $this->show('error', 'We could not get a clear photo of your face.');

            return;
        }

        $sent = rescue(fn () => Http::timeout(15)
            ->post('https://your-backend.example/api/selfies', ['image' => $image])
            ->successful(), false);

        $sent
            ? $this->show('done', 'Your selfie was sent successfully.')
            : $this->show('error', 'Your selfie could not be sent. Check your connection.');
    }

    #[On(FaceDetectionCancelled::class)]
    public function cancelled(): void
    {
        $this->show('ready', self::TIP);
    }

    #[On(FaceDetectionFailed::class)]
    public function detectionFailed(string $message = '', string $code = ''): void
    {
        $this->show('error', $code === 'camera_permission_denied'
            ? 'Please allow camera access in Settings.'
            : 'Something went wrong with the camera.');
    }

    private function show(string $step, string $message): void
    {
        $this->step = $step;
        $this->message = $message;
    }

    public function render(): View
    {
        return view('native.face-check');
    }
}
```

**2. Create its view**, `resources/views/native/face-check.blade.php`:

```blade
@php
    [$title, $color, $circle, $iosIcon, $androidIcon] = match ($step) {
        'sending' => ['Sending your selfie', '#4F46E5', 'bg-indigo-50 border-indigo-200', null, null],
        'done' => ['Selfie received', '#059669', 'bg-emerald-50 border-emerald-500', 'checkmark', 'check'],
        'error' => ['Let\'s try again', '#DC2626', 'bg-red-50 border-red-500', 'exclamationmark', 'priority_high'],
        default => ['Take a selfie', '#4F46E5', 'bg-indigo-50 border-indigo-600', 'faceid', 'face'],
    };
@endphp

<native:column class="w-full h-full bg-white safe-area px-6 py-8 items-center">
    <native:text class="text-base font-semibold text-slate-500">Face check</native:text>

    <native:column class="w-full flex-1 items-center justify-center gap-4">
        <native:column class="w-[220] h-[220] rounded-full border-4 items-center justify-center {{ $circle }}">
            @if ($step === 'sending')
                <native:activity-indicator size="lg" color="{{ $color }}" />
            @else
                <native:icon ios="{{ $iosIcon }}" android="{{ $androidIcon }}" size="96" color="{{ $color }}" />
            @endif
        </native:column>

        <native:text class="text-2xl font-bold text-slate-900 text-center mt-4">{{ $title }}</native:text>
        <native:text class="text-base text-slate-500 text-center">{{ $message }}</native:text>
    </native:column>

    @if ($step === 'ready' || $step === 'error')
        <native:pressable @press="openCamera" class="w-full bg-indigo-600 rounded-2xl py-4 items-center">
            <native:text class="text-lg font-semibold text-white">
                {{ $step === 'error' ? 'Try again' : 'Open camera' }}
            </native:text>
        </native:pressable>
    @endif
</native:column>
```

**3. Add the route** in `routes/mobile.php`:

```php
use App\NativeComponents\FaceCheck;
use Illuminate\Support\Facades\Route;

Route::native('/face-check', FaceCheck::class);
```

Open `/face-check` in the app and tap **Open camera**.

**Using Livewire instead?** The same methods work in a Livewire component. Replace
`Native\Mobile\Attributes\On` with `Native\Mobile\Attributes\OnNative`, and `#[On(...)]` with
`#[OnNative(...)]`.

## What you get back

`FaceDetection::open()` returns `true` if the camera is opening. The result arrives as one of these
events:

| Event | Data |
| --- | --- |
| `FacesDetected` | `count` and `faces`. From the camera, `count` is always 1. |
| `FaceDetectionCancelled` | The user closed the camera. |
| `FaceDetectionFailed` | `message` and `code`: `camera_permission_denied`, `camera_unavailable` or `detection_failed` |

Each item in `faces` contains:

| Key | Meaning |
| --- | --- |
| `image` | The face plus a 20% margin as a raw base64 JPEG, at most 800px on its longest side. `null` if encoding failed. |
| `headAngleY`, `headAngleZ` | Head turn and tilt, in degrees |
| `leftEyeOpen`, `rightEyeOpen`, `smiling` | 0 to 1 on Android; -1 when unknown, and always -1 on iOS |
| `width`, `height` | Face size in the full photo, in pixels (Android only) |
| `confidence` | 0 to 1 (iOS only) |

If your backend expects a data URI, prefix `image` with `data:image/jpeg;base64,`.

The camera's hints are in English. It uses the front camera, and closes itself after taking the photo.

## Checking a photo you already have

To check an existing image file instead of opening the camera:

```php
FaceDetection::detect($path); // same events as above
```

Here `count` can be 0 (no face, and `faces` is empty) or more than 1.

**The file is deleted after detection finishes**, whether or not a face was found, and also when
`FaceDetectionFailed` is sent. Pass a copy if you need to keep the original. If `detect()` returns
`false`, detection never started and the file is **not** deleted.

## Troubleshooting

- **Nothing happens when you tap the button:** check that both plugins appear in
  `php artisan native:plugin:list`, then run `native:run` again.
- **`open()` always returns `false`:** you are running the app through Jump, the app isn't running on a
  device, the plugin isn't registered, or the app hasn't been rebuilt with `native:run` since you
  installed the plugin.
- **`camera_unavailable`:** the device has no usable front camera. The iOS Simulator has no camera,
  so use a real iPhone.
