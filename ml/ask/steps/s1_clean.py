"""1단계. 겹친 문장과 뜻이 둘로 읽히는 문장을 빼서 clean.tsv 를 만들고, 뺀 줄과 까닭을 clean_log.tsv 에 적는다."""
import re,os; from common import *
# 앞뒤 말 없이는 두 코드가 다 맞는 문장. 어느 쪽으로 가르쳐도 틀린 답을 자신 있게 하게 되므로 뺀다.
DROP={('b',1195):'"빼줘"가 앱 기록을 지우라는 말(record)인지 신문을 대신 끊어 달라는 말(do_it)인지 정할 수 없음',
      ('d',698):'"내 용돈이 얼마인 셈"이 쓰고 남는 돈(money_left)인지 받는 돈(pay_amount)인지 정할 수 없음'}
RELABEL={}   # (작성자, 줄): (새 코드, 까닭). 읽어 본 결과 코드가 분명히 틀린 줄은 없었다
key=lambda s:re.sub('[^0-9a-z가-힣ㄱ-ㅎㅏ-ㅣ]','',s.lower())
def table():
    """남긴 줄과 손댄 줄의 기록"""
    seen={}; keep=[]; log=[]
    for w,i,s,c,n,t in raw():
        k=key(s)
        if (w,i) in DROP: log.append((w,i,s,c,'뺌',DROP[w,i])); continue
        if (w,i) in RELABEL: log.append((w,i,s,c,'고침 '+RELABEL[w,i][0],RELABEL[w,i][1])); c=RELABEL[w,i][0]
        if k in seen:
            a=seen[k]; assert a[3]==c,(a,s,c)
            log.append((w,i,s,c,'뺌',f'{a[0]} {a[1]}번째 줄 "{a[2]}"와 띄어쓰기·문장부호만 다름')); continue
        seen[k]=(w,i,s,c); keep.append((s,c,','.join(n) or '-',t,w,i))
    return keep,log
def text(head,rows): return head+'\n'+''.join('\t'.join(map(str,r))+'\n' for r in rows)
def made(): return text('said\tcode\tname\twhen\twriter\tline',table()[0])
if __name__=='__main__':
    keep,log=table()
    with open(os.path.join(OUT,'clean.tsv'),'w',encoding='utf-8') as f: f.write(made())
    with open(os.path.join(OUT,'clean_log.tsv'),'w',encoding='utf-8') as f: f.write(text('writer\tline\tsaid\tcode\tdone\twhy',log))
    print('남긴 줄',len(keep),'손댄 줄',len(log))
