"""Exercise the course demo through its public HTTP endpoints. Run against a dedicated test database."""
from __future__ import annotations
import argparse, io, json, uuid
from pathlib import Path
import requests

parser=argparse.ArgumentParser();parser.add_argument('--url',required=True);parser.add_argument('--result',type=Path);args=parser.parse_args()
base=args.url.rstrip('/'); root=Path(__file__).resolve().parents[1]
def session():
    s=requests.Session();s.trust_env=False;return s
def call(s,method,path,status=200,**kw):
    r=s.request(method,base+path,timeout=35,**kw)
    assert r.status_code==status,(method,path,r.status_code,r.text[:500]);return r
def login(name):
    s=session();call(s,'POST','/api/session/login',json={'username':name,'password':'SenZhi2026!'});return s
g=session()
assert call(g,'GET','/api/bootstrap').json()['species']==30
assert call(g,'GET','/api/species',params={'kind':'植物','q':'银杏'}).json()[0]['id']=='ginkgo'
call(g,'POST','/api/observations',status=401,data={'sample':'lotus'})
observer,expert,ranger,manager,other,admin=map(login,('observer','expert','ranger','manager','ranger2','admin'))
call(observer,'POST','/api/observations',status=400,files={'file':('not-an-image.jpg',b'not a photograph','image/jpeg')})
photos=root/'src/main/resources/static/photos'
actual={}
for species in ('lotus','kingfisher','ginkgo'):
    # Same user-supplied filename for different pixels. None of these requests supplies a sample ID.
    res=call(observer,'POST','/api/observations',files={'file':('classroom-upload.jpg',(photos/(species+'.jpg')).read_bytes(),'image/jpeg')},data={'note':'教学验证实拍上传入口。'}).json()
    assert res['candidates'][0]['id']==species,(species,res['candidates'])
    actual[species]=res
obs=actual['ginkgo']; oid=obs['id']; p='/api/observations/'+oid
assert call(observer,'GET',p+'/original').content==(photos/'ginkgo.jpg').read_bytes()
call(other,'GET',p,status=403)
assert '我的观察手记' in call(observer,'GET','/notebook').text
assert '观察说明' in call(observer,'GET','/notebook/'+oid+'/edit').text
assert '已编辑的观察说明' in call(observer,'POST','/notebook/'+oid+'/edit',data={'note':'已编辑的观察说明'}).text
assert call(observer,'POST',p+'/request',json={'note':'希望核对叶缘。'}).json()['state_code']=='PENDING'
assert any(i['id']==oid for i in call(expert,'GET','/api/observations?queue=true').json()['items'])
call(expert,'POST',p+'/reply',json={'action':'MORE','note':'请附完整叶片。'})
supp=call(observer,'POST',p+'/supplement',data={'note':'已补齐完整叶片。'},files={'file':('leaf.jpg',(photos/'ginkgo.jpg').read_bytes(),'image/jpeg')}).json()
assert supp['events'][-1]['has_photo'] in (True, 1)
assert call(expert,'GET',p+'/photo?event='+str(supp['events'][-1]['id'])).headers['Content-Type'].startswith('image/jpeg')
done=call(expert,'POST',p+'/reply',json={'action':'CONFIRMED','species':'ginkgo','note':'教学复核：叶片扇形。'}).json()
assert done['conclusion_name']=='银杏' and done['candidates']==obs['candidates']
assert [e['event_type'] for e in done['events']]==['SAVED','REQUEST','MORE','SUPPLEMENT','CONFIRMED']
call(expert,'POST',p+'/reply',status=409,json={'action':'MORE','note':'已完成'})
ns=call(observer,'GET','/api/notices').json();assert ns
call(observer,'POST',f"/api/notices/{ns[0]['id']}/read",json={})
# The offline classroom coordinate is stored as a declared exception; a manager must review it.
task=call(manager,'POST','/api/field/tasks',json={'title':'点位验收测试','areaId':'area-forest','note':'一处样点','points':[{'name':'林缘入口','lat':40.0014,'lng':116.3384,'radius':80}]}).json()['id']
tp='/api/field/tasks/'+task; t=call(ranger,'GET',tp).json(); point=t['points'][0]['id']; pp=tp+'/points/'+point
call(other,'GET',tp,status=403);call(ranger,'POST',tp+'/start',json={})
call(ranger,'POST',tp+'/submit',status=409,json={})
form={'source':'DEMO','lat':40.0014,'lng':116.3384,'note':'当前在电脑上使用标记的教学点位。','fixReason':'教学模拟定位（课堂坐标）'}
assert call(ranger,'POST',pp+'/visit',files={'file':('v1.jpg',(photos/'lotus.jpg').read_bytes(),'image/jpeg')},data=form).json()['result']=='EXCEPTION'
call(ranger,'POST',tp+'/submit',status=409,json={})
call(manager,'POST',pp+'/approve',json={'note':'核对来源，接受本次教学补位。'})
call(ranger,'POST',tp+'/submit',json={});call(manager,'POST',tp+'/review',json={'result':'RETURNED','note':'请补一张清晰的照片。'})
assert call(ranger,'GET',tp).json()['correction_required']
call(ranger,'POST',tp+'/submit',status=409,json={})

# A second window can still have the previous photo open when a worker replaces it.
first_visit = call(manager,'GET',tp).json()['points'][0]['visit_id']
first_photo = call(manager,'GET',pp+'/photo',params={'visit':first_visit}).content
call(ranger,'POST',pp+'/visit',files={'file':('v2.jpg',(photos/'ginkgo.jpg').read_bytes(),'image/jpeg')},data={**form, 'note':'补交另一张现场照片。'})
current_visit = call(manager,'GET',tp).json()['points'][0]['visit_id']
assert current_visit != first_visit
assert call(manager,'GET',pp+'/photo',params={'visit':first_visit,'archived':'1'}).content == first_photo
current_photo = call(manager,'GET',pp+'/photo',params={'visit':current_visit}).content
assert current_photo != first_photo and current_photo == call(manager,'GET',pp+'/photo').content
call(manager,'GET',pp+'/photo',params={'visit':'missing-visit'},status=404)
call(manager,'POST',pp+'/approve',json={'visitId':first_visit,'note':'旧窗口'},status=409)
call(manager,'POST',pp+'/approve',json={'note':'旧版客户端未指定照片'},status=409)
assert call(manager,'GET',tp).json()['points'][0]['result_code'] == 'EXCEPTION'
call(manager,'POST',pp+'/approve',json={'visitId':current_visit,'note':'已查看替换后的照片。'})
assert not call(ranger,'GET',tp).json()['correction_required']
call(ranger,'POST',tp+'/submit',json={})
call(manager,'POST',tp+'/review',json={'result':'RETURNED','note':'请补充设备位置。'})
call(ranger,'POST',tp+'/submit',status=409,json={})
field=call(ranger,'POST',pp+'/visit',files={'file':('field.jpg',(photos/'lotus.jpg').read_bytes(),'image/jpeg')},data={'source':'GPS','lat':40.0014,'lng':116.3384,'accuracy':8,'note':'测试定位输入，验证服务端距离计算。'}).json()
assert field['result']=='VERIFIED' and field['distance']<1
call(ranger,'POST',tp+'/submit',json={});call(manager,'POST',tp+'/review',json={'result':'DONE','note':'资料齐全。'})
assert call(manager,'GET',tp).json()['state_code']=='DONE'
csv=call(manager,'GET',tp+'/export').content.decode('utf-8-sig');assert 'WGS84' in csv and 'GPS' in csv
assert call(admin,'GET','/api/admin').json()['records']>=3
call(observer,'POST','/api/session/logout',json={});call(observer,'GET',p,status=401)
result={'model':done['model_name'],'top1':{k:round(v['candidates'][0]['similarity'],4) for k,v in actual.items()},'observation':oid,'task':task,'review':'CONFIRMED','field':'DONE'}
print(json.dumps(result,ensure_ascii=False,indent=2))
if args.result:args.result.write_text(json.dumps(result,ensure_ascii=False),encoding='utf8')
