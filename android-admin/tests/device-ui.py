"""Small adb harness for the task-owned emulator; targets observed accessibility nodes."""
import subprocess,xml.etree.ElementTree as ET,re,sys
ADB='/Users/espitman/Library/Android/sdk/platform-tools/adb'
BASE=[ADB,'-s','emulator-5560']
def cmd(*args):return subprocess.run(BASE+list(args),check=True,capture_output=True).stdout
def snapshot():
 cmd('shell','uiautomator','dump','/sdcard/sibitv-observed.xml')
 return ET.fromstring(cmd('exec-out','cat','/sdcard/sibitv-observed.xml'))
def tap(label,by_id=False):
 tree=snapshot()
 matches=[e for e in tree.iter('node') if (e.get('resource-id')==label if by_id else e.get('text')==label or e.get('content-desc')==label)]
 if not matches:raise RuntimeError('Missing node: '+label+'; visible: '+str([e.get('text') for e in tree.iter('node') if e.get('text')]))
 target=next((e for e in matches if e.get('clickable')=='true'),matches[0])
 a=list(map(int,re.findall(r'\d+',target.get('bounds'))));cmd('shell','input','tap',str((a[0]+a[2])//2),str((a[1]+a[3])//2))
if __name__=='__main__':
 op=sys.argv[1]
 if op=='tap':tap(sys.argv[2])
 elif op=='id':tap(sys.argv[2],True)
 elif op=='type':cmd('shell','input','text',sys.argv[2])
 elif op=='list':
  for e in snapshot().iter('node'):
   if e.get('text'):print(e.get('class'),e.get('text'),e.get('resource-id'),e.get('bounds'))
