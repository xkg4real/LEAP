# 규칙으로 만드는 새 문장: 이름 바꾸기, 때 바꾸기, 앞뒤 잇기, 맞춤법 흐트리기. 첫 칸은 재료가 나온 작성자들.
import numpy as np,re,sys
import os; from common import *; load=raw; os.makedirs(WORK,exist_ok=True); os.chdir(WORK)   # 중간 결과는 WORK 에 쓴다
CHO='ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ'
rng=np.random.default_rng(11); R=load(); pick=lambda x:x[int(rng.integers(len(x)))]
GROUP=dict(shop=['shop_amount'],item=['item_amount','item_date','item_paid','item_last','item_year','item_change','item_stop_saving','cancel_how','do_it'],goal=['goal_progress','goal_target'],dep=['deposit_amount','maturity','saving_plan'],loan=['loan_amount'])
pool={}
for g,cs in GROUP.items():
    for r in R:
        if r[3] in cs:
            for n in r[4]: pool.setdefault((r[0],g),[]).append(n)
WHEN=['이번 달','이번달','이달','지난달','저번 달','저번달','오늘','내일','어제','이번 주','이번주','다음 주','담주','다음 달','담달','작년','올해','지난주']
WR=re.compile('|'.join(sorted(WHEN,key=len,reverse=True)))
TAIL=['','','','ㅋㅋ','ㅎㅎ','ㅠㅠ','?','??','..','!','요','좀',' 좀',' 알려줘',' 궁금해','ㅇㅇ','~',' 말해봐',' 보여줘']
HEAD=['','','','아 ','야 ','저기 ','혹시 ','근데 ','아니 ','그러니까 ','있잖아 ','음 ','나 ','내 ','우리 ','헐 ']
V='ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ'
SW={'ㅐ':'ㅔ','ㅔ':'ㅐ','ㅙ':'ㅞㅚ','ㅚ':'ㅙㅐ','ㅞ':'ㅙ','ㅗ':'ㅜㅓ','ㅜ':'ㅡㅗ','ㅓ':'ㅏㅗ','ㅏ':'ㅓㅑ','ㅕ':'ㅓㅛ','ㅛ':'ㅕㅗ','ㅢ':'ㅣㅡ','ㅣ':'ㅢㅏ','ㅡ':'ㅜ','ㅖ':'ㅔ','ㅒ':'ㅐ','ㅝ':'ㅓ','ㅟ':'ㅣ','ㅘ':'ㅏ','ㅑ':'ㅏ','ㅠ':'ㅜ'}
def typo(s):
    o=list(s); idx=[i for i,c in enumerate(o) if '가'<=c<='힣']
    if not idx: return s
    for i in rng.permutation(idx)[:1+int(rng.random()<.3)]:
        c=ord(o[i])-0xAC00; a,b,k=c//588,c%588//28,c%28; z=rng.random()
        if z<.35: b=V.index(pick(SW[V[b]]))
        elif z<.6: k=0 if k else int(pick([4,8,16,21,20]))
        elif z<.75: k={19:20,20:19,1:2,2:1,17:18,18:17,22:19,25:7,7:19}.get(k,k)
        elif z<.9: a={0:1,1:0,3:4,4:3,7:8,8:7,9:10,10:9,12:13,13:12,15:0,16:3,17:7}.get(a,a)
        else: o[i]=o[i]+o[i] if rng.random()<.5 else ''; continue
        o[i]=chr(0xAC00+a*588+b*28+k)
    return ''.join(o)
def spacing(s):
    if rng.random()<.35: return s.replace(' ','')
    return ''.join('' if c==' ' and rng.random()<.4 else c for c in s)
def swapname(r):
    s=r[2]; g=next((g for g,cs in GROUP.items() if r[3] in cs),None)
    for n in r[4]:
        p=pool.get((r[0],g or 'item'));
        if p: s=s.replace(n,pick(p),1)
    return s
def swapwhen(s): return WR.sub(lambda m:pick(WHEN),s,count=1)
by={}
for r in R: by.setdefault(r[3],[]).append(r)
out=set(); N=int(sys.argv[1]); allr=R; src={r[2] for r in R}
while len(out)<N:
    r=pick(allr); w=r[0]; s=r[2]; z=rng.random()
    if z<.45:   # 잇기
        q=pick(by[r[3]]) if rng.random()<.7 else pick(allr); a,b=s.split(),q[2].split()
        if len(a)<2 or len(b)<2: continue
        i=int(rng.integers(1,len(a))); j=int(rng.integers(1,len(b))); s=' '.join(a[:i]+b[j:]); w=''.join(sorted(set(w+q[0])))
        if rng.random()<.3: s=swapwhen(s)
    elif z<.7: s=swapname(r) if r[4] else swapwhen(s)
    if rng.random()<.45: s=(pick(HEAD)+s.rstrip('?!. ')+pick(TAIL)).strip()
    if rng.random()<.45: s=typo(s)
    if rng.random()<.3: s=spacing(s)
    if s in src or not 2<=len(s)<=60: continue
    out.add((w,s))
with open('rule.tsv','w',encoding='utf-8') as g:
    for w,s in sorted(out): g.write(f'{w}\t-1\t{s}\n')
print(len(out)); 
for w,s in [sorted(out)[i] for i in rng.integers(0,len(out),25)]: print(w,s)
