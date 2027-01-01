package com.armageddon.yonetici.shizuku;
import android.os.ParcelFileDescriptor;
interface IRestrictedAccess {
    void destroy() = 16777114;
    String[] list(String relative) = 1;
    ParcelFileDescriptor openRead(String relative) = 2;
}
