// Interface shape from the Apache-2.0 S-Pen-Remote-Open-SDK (David Allison)
package com.samsung.android.sdk.penremote;

import com.samsung.android.sdk.penremote.ISpenEventListener;

interface ISPenRemoteService {
   void registerSpenEventListener(int type, ISpenEventListener listener);
   void unregisterSpenEventListener(int type, ISpenEventListener listener);
}
