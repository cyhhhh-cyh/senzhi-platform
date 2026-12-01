"""Refresh licensed sample photographs and their attribution for the local catalog."""
import concurrent.futures, io, json, os, re, threading, time
from pathlib import Path
import requests
from PIL import Image, ImageOps
ROOT=Path(__file__).resolve().parents[1]
RES=ROOT/'src/main/resources'
OUT=RES/'static/photos'; OUT.mkdir(parents=True,exist_ok=True)
LOCK=threading.Lock()
META=ROOT/'tools'/'photo-metadata';META.mkdir(exist_ok=True)
def get(url,params=None):
 last=None
 for n in range(6):
  try:
   r=requests.get(url,params=params,timeout=(7,28),headers={'User-Agent':'SenzhiStudentDemo/1.0 (noncommercial education)'})
   r.raise_for_status();return r
  except requests.RequestException as err:last=err;time.sleep(0.5+n*.2)
 raise last
def one(row):
 id,cn,latin,group,family,en,visual,clue,habitat=row.split('|')
 record=dict(id=id,cn=cn,latin=latin,kind=group,family=family,en=en,visual=visual,clue=clue,habitat=habitat)
 dest=OUT/(id+'.jpg');saved=META/(id+'.json')
 if saved.exists() and dest.exists():return {**record,**json.loads(saved.read_text(encoding='utf8'))}
 try:
  data=get('https://api.inaturalist.org/v1/taxa',{'q':latin,'per_page':5}).json()['results']
  taxon=next((t for t in data if t['name'].lower()==latin.lower()),None)
  if not taxon:raise ValueError('no exact match')
  photo=taxon.get('default_photo') or {}
  valid={'cc-by','cc-by-nc','cc-by-sa','cc-by-nc-sa','cc0'}
  if photo.get('license_code') not in valid:
   obs=get('https://api.inaturalist.org/v1/observations',{'taxon_id':taxon['id'],'photo_license':'CC-BY,CC-BY-SA,CC0','quality_grade':'research','per_page':8,'order_by':'votes'}).json()['results']
   photo=next(x for o in obs for x in o['photos'] if x.get('license_code') in valid)
  u=photo.get('medium_url') or photo['url'].replace('/square.','/medium.')
  size='large' if id in ('kingfisher','ginkgo','lotus') else 'medium'
  u=u.replace('/medium.','/'+size+'.');img=ImageOps.exif_transpose(Image.open(io.BytesIO(get(u).content))).convert('RGB')
  img.thumbnail((1500,1050) if size=='large' else (850,850));img.save(dest,'JPEG',quality=87,optimize=True)
  detail=dict(photo='/photos/'+id+'.jpg',credit=photo.get('attribution') or '',source='https://www.inaturalist.org/taxa/'+str(taxon['id']),photoSource='https://www.inaturalist.org/photos/'+str(photo['id']),license=photo['license_code'])
  saved.write_text(json.dumps(detail,ensure_ascii=False),encoding='utf8')
  with LOCK:print('photo',id,img.size,flush=True)
 except Exception as e:
  with LOCK:print('unavailable',id,str(e)[:95],flush=True)
  detail=dict(photo=None,credit='',source='https://www.gbif.org/species/search?q='+requests.utils.quote(latin),photoSource='',license='')
 return {**record,**detail}
if __name__=='__main__':
 rows=(ROOT/'tools/species.txt').read_text(encoding='utf-8-sig').strip().splitlines()
 with concurrent.futures.ThreadPoolExecutor(5) as e: records=list(e.map(one,rows))
 target=RES/'catalog.json';target.write_text(json.dumps(records,ensure_ascii=False,indent=2),encoding='utf8');print('catalog',len(records),sum(bool(r['photo']) for r in records))
