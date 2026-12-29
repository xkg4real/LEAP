"""6단계. 작성자를 빼고 잰 점수(WORK/lowo.npz)로 표를 만든다. 겹친 문장은 뺀다."""
import numpy as np,collections,sys; from common import *; import softmax as S
R=clean(); z=np.load(os.path.join(WORK,'lowo.npz')); y,once,W,T=z['y'],z['once'],z['W'],float(z['T']); C=len(CODES)
G={}   # 답 화면이 같거나 거의 같은 코드. 앱에 대표 질문을 넣어 답을 견주어 정했다
for g in (['total_amount','total_list','total_count'],['subs_amount','subs_list','subs_count'],['fixed_amount','fixed_list','fixed_count'],['spent_amount','spent_list','spent_count'],
          ['next_due','due_soon','due_left'],['asset_net','asset_list'],['goal_progress','goal_target']):
    for c in g: G[CODES.index(c)]=CODES.index(g[0])
g=lambda a:np.array([G.get(int(c),int(c)) for c in a]); NO=np.isin(y,[CODES.index(c) for c in ('out','do_it','record')]); idx=lambda *c:[CODES.index(x) for x in c]
def by(v): return round(100*np.mean([v[(W==w)&once].mean() for w in 'abcd']),1)
for nm,L in (('고른 모델(4비트)',z['L']),('문장만 배운 선형',z['Lp'])):
    p=L.argmax(1); o=np.argsort(-L,1)[:,:3]; print(f'## {nm}: 정확도 {by(p==y)} [{", ".join(str(round(100*(p==y)[(W==w)&once].mean(),1)) for w in "abcd")}] · 셋 안 {by((o==y[:,None]).any(1))} · 같은 답끼리 묶으면 {by(g(p)==g(y))} · 묶고 셋 안 {by((np.array([g(r) for r in o])==g(y)[:,None]).any(1))}')
L=z['L']; P=S.sm(L/T); p=P.argmax(1); mx=P.max(1); m=once; ok=p==y; okg=g(p)==g(y)
print('\n확률 기준 | 답하는 비율 | 답한 것 중 맞음 | 전체 중 자신 있게 틀림 | 묶어서 틀림')
for t in (0,.3,.4,.5,.6,.7,.8,.9,.95): a=m&(mx>=t); print(f'{t:.2f} | {100*a.sum()/m.sum():.1f} | {100*ok[a].mean():.1f} | {100*(a&~ok).sum()/m.sum():.1f} | {100*(a&~okg).sum()/m.sum():.1f}')
print('확률 칸마다 실제 정확도',[(f'{a:.1f}~{a+.1:.1f}',int(((mx>=a)&(mx<a+.1)&m).sum()),round(100*ok[(mx>=a)&(mx<a+.1)&m].mean(),0)) for a in np.arange(.1,1,.1) if ((mx>=a)&(mx<a+.1)&m).sum()])
print('\n거절해야 할 말')
for c in ('out','do_it','record'):
    a=m&(y==CODES.index(c)); q=~np.isin(p,idx('out','do_it','record')); print(c,a.sum(),'맞음',round(100*ok[a].mean(),1),'질문으로 잘못 읽음',{t:round(100*(q&(mx>=t))[a].mean(),1) for t in (0,.5,.7,.9)},collections.Counter(CODES[k] for k in p[a&q]).most_common(6))
a=m&~NO; q=np.isin(p,idx('out','do_it','record')); print('질문인데 거절로 읽음',a.sum(),round(100*q[a].mean(),1),collections.Counter(CODES[k] for k in p[a&q]))
cf=collections.Counter((CODES[a_],CODES[b_]) for a_,b_ in zip(y[m&~ok],p[m&~ok])); print('\n많이 헷갈리는 짝(정답 > 고른 것)',', '.join(f'{a_}>{b_} {n}' for (a_,b_),n in cf.most_common(28)))
print('코드별 재현율 낮은 순',[(CODES[c],round(100*ok[m&(y==c)].mean()),int((m&(y==c)).sum())) for c in sorted(range(C),key=lambda c:ok[m&(y==c)].mean())[:16]])
