"""Generate fixed text vectors for the two-tower OpenAI CLIP model. Runtime needs only the image tower."""
import argparse, hashlib, json, re
from pathlib import Path
from functools import lru_cache
import numpy as np
import onnxruntime as ort

def make_encoder(tokenizer):
    model=tokenizer['model'];vocab=model['vocab']
    ranks={tuple(m.split() if isinstance(m,str) else m):i for i,m in enumerate(model['merges'])}
    @lru_cache(maxsize=None)
    def bpe(word):
        pieces=tuple(word[:-1])+(word[-1]+'</w>',)
        while len(pieces)>1:
            pairs=list(zip(pieces,pieces[1:])); pair=min(pairs,key=lambda p:ranks.get(p,10**9))
            if pair not in ranks:break
            merged=[];n=0
            while n<len(pieces):
                if n+1<len(pieces) and pieces[n:n+2]==pair:merged.append(''.join(pair));n+=2
                else:merged.append(pieces[n]);n+=1
            pieces=tuple(merged)
        return [vocab[x] for x in pieces]
    def encode(text):
        # Our English prompts contain only ASCII words, digits and punctuation.
        ids=[vocab['<|startoftext|>']]
        for fragment in re.findall(r"[a-z]+|[0-9]|[^\s\w]",text.lower()):ids.extend(bpe(fragment))
        return ids[:76]+[vocab['<|endoftext|>']]
    return encode

def main():
    a=argparse.ArgumentParser();a.add_argument('text_onnx',type=Path);a.add_argument('tokenizer',type=Path);args=a.parse_args()
    root=Path(__file__).resolve().parents[1]
    encode=make_encoder(json.loads(args.tokenizer.read_text(encoding='utf8')))
    options=ort.SessionOptions();options.intra_op_num_threads=4;options.inter_op_num_threads=1
    sess=ort.InferenceSession(str(args.text_onnx),sess_options=options,providers=['CPUExecutionProvider'])
    print('inputs',[(i.name,i.shape) for i in sess.get_inputs()],'outputs',[(o.name,o.shape) for o in sess.get_outputs()],flush=True)
    specs={}
    for row in (root/'tools/species.txt').read_text(encoding='utf8').strip().splitlines():
        key,cn,latin,group,family,en,visual,*_=row.split('|')
        specs[key]=[f'a wildlife photograph of a {en}.',f'a photo of {visual}.',f'a close up photo of {en}, {latin}.']
    specs['_other_object']=['a photograph of an ordinary indoor object.','a photograph of a computer, furniture or a vehicle.','a drawing, a screenshot, text or a building.']
    specs['_other_animal']=['a pet dog or domestic cat.','a portrait of a human person.','livestock, an elephant or a zoo animal.']
    specs['_other_scene']=['a wide landscape, not a close up of a species.','a plate of cooked food and tableware.','an empty blurry picture with no recognizable object.']
    result={}
    for key,prompts in specs.items():
        enc=[encode(t) for t in prompts];length=max(map(len,enc)); ids=np.full((len(enc),length),49407,dtype=np.int64);mask=np.zeros_like(ids)
        for i,row in enumerate(enc):ids[i,:len(row)]=row;mask[i,:len(row)]=1
        feed={i.name:(mask if 'mask' in i.name else ids) for i in sess.get_inputs()}
        out=sess.run(['text_embeds'],feed)[0];out=out/np.linalg.norm(out,axis=1,keepdims=True); mean=out.mean(axis=0);mean/=np.linalg.norm(mean)
        result[key]=[round(float(v),7) for v in mean]
    (root/'src/main/resources/clip-text-vectors.json').write_text(json.dumps(result,separators=(',',':')),encoding='utf8')
    print('wrote',len(result),'vectors',len(next(iter(result.values()))))
if __name__=='__main__':main()
