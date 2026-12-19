// Interface shape from the Apache-2.0 S-Pen-Remote-Open-SDK (David Allison)
package com.samsung.android.sdk.penremote;

import com.samsung.android.sdk.penremote.SpenEvent;

interface ISpenEventListener {
    void onEvent(in SpenEvent event);
}
