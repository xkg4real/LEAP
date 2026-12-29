import json,os,pickle,zipfile,numpy as np,jax,jax.numpy as jnp,functools
from tokenizers import Tokenizer
from common import HF as _HF; HF=_HF+'/'
def load_bin(path):
    """torch 없이 pytorch_model.bin(zip 형식)을 읽는다. 텐서 말고 다른 객체는 만들지 않는다."""
    z=zipfile.ZipFile(path); root=z.namelist()[0].split('/')[0]
    DT={'FloatStorage':np.float32,'LongStorage':np.int64,'HalfStorage':np.float16}
    class S: pass
    def rebuild(st,off,size,stride,*a):
        n=int(np.prod(size)) if size else 1
        return np.lib.stride_tricks.as_strided(st[off:],size,[s*st.itemsize for s in stride]).copy() if size else st[off]
    class U(pickle.Unpickler):
        def find_class(self,m,n):
            if n=='_rebuild_tensor_v2': return rebuild
            if n=='OrderedDict': import collections; return collections.OrderedDict
            if n in DT: return n
            raise pickle.UnpicklingError(m+'.'+n)
        def persistent_load(self,p): return np.frombuffer(z.read(f'{root}/data/{p[2]}'),DT[p[1]])
    return U(z.open(f'{root}/data.pkl')).load()
def load_model(name,layers=None):
    d=HF+name+'/'; cfg=json.load(open(d+'config.json'))
    if os.path.exists(d+'model.safetensors'):
        from safetensors.numpy import load_file; sd=load_file(d+'model.safetensors')
    else: sd=load_bin(d+'pytorch_model.bin')
    sd={k.replace('electra.','').replace('bert.',''):np.asarray(v,np.float32) for k,v in sd.items() if v.dtype!=np.int64}
    L=layers or list(range(cfg['num_hidden_layers']))
    P=dict(word=sd['embeddings.word_embeddings.weight'],pos=sd['embeddings.position_embeddings.weight'][:64],typ=sd['embeddings.token_type_embeddings.weight'][0],
           eg=sd['embeddings.LayerNorm.weight'],eb=sd['embeddings.LayerNorm.bias'])
    if 'embeddings_project.weight' in sd: P['prj']=sd['embeddings_project.weight']; P['prjb']=sd['embeddings_project.bias']
    P['layers']=[]
    for i in L:
        p=f'encoder.layer.{i}.'; g=lambda k:sd[p+k]
        P['layers'].append(dict(q=g('attention.self.query.weight'),qb=g('attention.self.query.bias'),k=g('attention.self.key.weight'),kb=g('attention.self.key.bias'),
          v=g('attention.self.value.weight'),vb=g('attention.self.value.bias'),o=g('attention.output.dense.weight'),ob=g('attention.output.dense.bias'),
          g1=g('attention.output.LayerNorm.weight'),b1=g('attention.output.LayerNorm.bias'),f=g('intermediate.dense.weight'),fb=g('intermediate.dense.bias'),
          h=g('output.dense.weight'),hb=g('output.dense.bias'),g2=g('output.LayerNorm.weight'),b2=g('output.LayerNorm.bias')))
    return cfg,P
def tokenizer(name):
    d=HF+name+'/'
    if os.path.exists(d+'tokenizer.json'): t=Tokenizer.from_file(d+'tokenizer.json')
    else:
        from tokenizers import models,normalizers,pre_tokenizers,processors
        v={l:i for i,l in enumerate(open(d+'vocab.txt',encoding='utf-8').read().split('\n')) if l}
        t=Tokenizer(models.WordPiece(v,unk_token='[UNK]',max_input_chars_per_word=100))
        t.normalizer=normalizers.BertNormalizer(lowercase=False,strip_accents=False); t.pre_tokenizer=pre_tokenizers.BertPreTokenizer()
    t.no_padding(); t.no_truncation(); return t
def ln(x,g,b): 
    m=x.mean(-1,keepdims=True); s=((x-m)**2).mean(-1,keepdims=True); return (x-m)/jnp.sqrt(s+1e-12)*g+b
def drop(x,r,key): return x if key is None else jnp.where(jax.random.bernoulli(key,1-r,x.shape),x/(1-r),0)
def encode(P,ids,mask,heads,key=None,rate=.1):
    """ids: B,T  mask: B,T(1/0). 뒤정규화(post-LN) BERT"""
    x=P['word'][ids]+P['pos'][:ids.shape[1]]+P['typ']; x=ln(x,P['eg'],P['eb'])
    ks=iter(jax.random.split(key,3*len(P['layers'])+1)) if key is not None else iter([None]*999)
    x=drop(x,rate,next(ks))
    if 'prj' in P: x=x@P['prj'].T+P['prjb']
    B,T,D=x.shape; hs=[x]
    am=jnp.where(mask[:,None,None,:]>0,0.,-1e9)
    for l in P['layers']:
        sp=lambda y:y.reshape(B,T,heads,D//heads).transpose(0,2,1,3)
        q,k,v=sp(x@l['q'].T+l['qb']),sp(x@l['k'].T+l['kb']),sp(x@l['v'].T+l['vb'])
        a=jax.nn.softmax(q@k.transpose(0,1,3,2)/np.sqrt(D//heads)+am,-1); a=drop(a,rate,next(ks))
        y=(a@v).transpose(0,2,1,3).reshape(B,T,D)@l['o'].T+l['ob']
        x=ln(x+drop(y,rate,next(ks)),l['g1'],l['b1'])
        y=jax.nn.gelu(x@l['f'].T+l['fb'],approximate=False)@l['h'].T+l['hb']
        x=ln(x+drop(y,rate,next(ks)),l['g2'],l['b2']); hs.append(x)
    return x,hs
def pool(x,mask): m=mask[...,None]; return (x*m).sum(1)/m.sum(1)

def ids_of(t,name,text):
    """KoELECTRA 는 [CLS] ... [SEP] 를 손으로 붙인다. 나머지는 tokenizer.json 이 붙인다."""
    e=t.encode(text).ids
    return [2]+e+[3] if name=='koes' else e
