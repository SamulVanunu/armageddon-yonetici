# Shizuku preview / Shizuku önizleme
- Optional; normal local operations and OBB installer setting remain unchanged.
- Official Shizuku API/provider 13.1.5, no embedded ADB, pairing, auto-start, shell commands or silent grants.
- Open Android/data or Android/obb on primary storage, then Advanced access (Shizuku). Connect after the separately installed Shizuku service is running. Accept its permission prompt. No connection if permission is denied.
- UserService only accepts the owning app UID and reads the current Android user's shared Android/data and Android/obb. It has no private /data access, write/delete/rename command interface, or network operations. Export is a read of a tapped file to an Android document chosen by the user.
- First real-device acceptance: create disposable test data in another test app's external-files directory; check list/display and exported SHA256, cancel permission, stop the service, reconnect, and check ordinary file access with Shizuku absent. Confirm no read of private directories or other Android users. Source files must remain unchanged.
- Wi-Fi/USB/root requirements for starting Shizuku depend on device and mode; this feature does not start Shizuku itself. This is not a stable release or a claim of verified phone behavior.
