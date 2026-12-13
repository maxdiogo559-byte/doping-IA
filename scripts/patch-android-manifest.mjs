import fs from "node:fs";
import path from "node:path";

const manifest = path.resolve("android/app/src/main/AndroidManifest.xml");
if (!fs.existsSync(manifest)) throw new Error("AndroidManifest.xml não foi gerado pelo Capacitor.");
let xml = fs.readFileSync(manifest, "utf8");
const permissions = [
  'android.permission.INTERNET',
  'android.permission.ACCESS_NETWORK_STATE',
  'android.permission.CAMERA',
  'android.permission.RECORD_AUDIO',
  'android.permission.POST_NOTIFICATIONS',
  'android.permission.VIBRATE'
];
for (const permission of permissions) {
  const tag = `<uses-permission android:name="${permission}"`;
  if (!xml.includes(tag)) xml = xml.replace("<application", `${tag} />\\n    <application`);
}
if (!xml.includes('android.hardware.camera"')) {
  xml = xml.replace("<application", '<uses-feature android:name="android.hardware.camera" android:required="false" />\\n    <application');
}
fs.writeFileSync(manifest, xml);
console.log("Permissões Android adicionadas ao manifesto.");
