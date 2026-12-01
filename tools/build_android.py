"""Build the small Android WebView client using the official SDK tools, without Gradle."""
import argparse, os, shutil, subprocess, tempfile, zipfile
from pathlib import Path
def main():
 a=argparse.ArgumentParser();a.add_argument('--jdk',type=Path,required=True);a.add_argument('--platform',type=Path,required=True,help='path to android.jar');a.add_argument('--tools',type=Path,required=True,help='Android build-tools directory');a.add_argument('--work',type=Path,required=True);args=a.parse_args()
 root=Path(__file__).resolve().parents[1]; w=args.work;w.mkdir(exist_ok=True,parents=True)
 src=w/'src';shutil.copytree(root/'android',src,dirs_exist_ok=True)
 classes=w/'classes';classes.mkdir(exist_ok=True); dex=w/'dex';dex.mkdir(exist_ok=True)
 j=args.jdk/'bin'; tools=args.tools; ext='.exe' if os.name=='nt' else ''
 def run(*cmd):
  subprocess.run([str(i) for i in cmd],check=True,cwd=w)
 run(j/('javac'+ext),'-source','8','-target','8','-Xlint:-options','-encoding','UTF-8','-classpath',args.platform,'-d',classes,*list((src/'src').rglob('*.java')))
 run(j/('jar'+ext),'cf',w/'classes.jar','-C',classes,'.')
 run(j/('java'+ext),'-cp',tools/'lib/d8.jar','com.android.tools.r8.D8','--min-api','24','--lib',args.platform,'--output',dex,w/'classes.jar')
 aapt=tools/('aapt2'+ext)
 run(aapt,'compile','--dir',src/'res','-o',w/'res.zip')
 run(aapt,'link','-I',args.platform,'--manifest',src/'AndroidManifest.xml','-o',w/'ui.apk',w/'res.zip')
 with zipfile.ZipFile(w/'ui.apk','a') as z:z.write(dex/'classes.dex','classes.dex',compress_type=zipfile.ZIP_DEFLATED)
 run(tools/('zipalign'+ext),'-f','4',w/'ui.apk',w/'aligned.apk')
 key=w/'demo-signing.p12'
 if not key.exists():run(j/('keytool'+ext),'-genkeypair','-noprompt','-keystore',key,'-storepass','android','-keypass','android','-alias','senzhi-demo','-keyalg','RSA','-keysize','2048','-validity','3650','-dname','CN=Senzhi Classroom Demo')
 signer=[j/('java'+ext),'-jar',tools/'lib/apksigner.jar']
 signed=w/'senzhi-mobile.apk'
 run(*signer,'sign','--ks',key,'--ks-pass','pass:android','--out',signed,w/'aligned.apk')
 run(*signer,'verify','--verbose',signed)
 (root/'dist').mkdir(exist_ok=True);shutil.copyfile(signed,root/'dist/senzhi-mobile.apk')
 print('Signed APK:',root/'dist/senzhi-mobile.apk')
if __name__=='__main__':main()
