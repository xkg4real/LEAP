"""폴더 위치와 자료 읽기. 모든 단계가 함께 쓴다."""
import os
ASK=os.path.dirname(os.path.dirname(os.path.abspath(__file__)))                       # ml/ask
OUT=os.environ.get('ASK_OUT',os.path.join(ASK,'out'))                                 # 만든 가중치와 고친 자료. 저장소에 넣지 않는다
WORK=os.environ.get('ASK_WORK',os.path.join(ASK,'work'))                              # 중간 결과. 지워도 된다
HF=os.environ.get('ASK_HF',os.path.join(ASK,'hf'))                                    # 받아 둔 공개 모델
CODES=[l.split('\t')[0] for l in open(os.path.join(ASK,'codes.tsv'),encoding='utf-8').read().strip().split('\n')[1:]]
def raw():
    """네 파일 그대로: (작성자, 줄번호, 문장, 코드, 이름들, 때)"""
    out=[]
    for w in 'abcd':
        for i,l in enumerate(open(os.path.join(ASK,'data',w+'.tsv'),encoding='utf-8').read().split('\n')):
            if i==0 or not l: continue
            s,c,n,t=l.split('\t'); out.append((w,i+1,s,c,[] if n=='-' else n.split(','),t))
    return out
def clean():
    """고친 자료: 같은 모양"""
    out=[]
    for l in open(os.path.join(OUT,'clean.tsv'),encoding='utf-8').read().split('\n')[1:]:
        if l: s,c,n,t,w,i=l.split('\t'); out.append((w,int(i),s,c,[] if n=='-' else n.split(','),t))
    return out
