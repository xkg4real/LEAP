"""문장 -> 특징 번호. spec.md 와 글자 하나까지 같아야 한다. check.py 도 쓰므로 표준 라이브러리만으로 불러올 수 있게 둔다."""
CHO=[0x3131,0x3132,0x3134,0x3137,0x3138,0x3139,0x3141,0x3142,0x3143,0x3145,0x3146,0x3147,0x3148,0x3149,0x314A,0x314B,0x314C,0x314D,0x314E]
JONG=[0,0x3131,0x3132,0x3133,0x3134,0x3135,0x3136,0x3137,0x3139,0x313A,0x313B,0x313C,0x313D,0x313E,0x313F,0x3140,0x3141,0x3142,0x3144,0x3145,0x3146,0x3147,0x3148,0x314A,0x314B,0x314C,0x314D,0x314E]
def normalize(text):
    """소문자로, 숫자 덩어리는 0 하나로, 한글·영문이 아닌 글자는 빈칸 하나로. 앞뒤에 빈칸을 하나씩 둔다."""
    out=[32]; i=0; n=len(text)
    while i<n:
        c=ord(text[i])
        if 48<=c<=57:
            i+=1
            while i<n and (48<=ord(text[i])<=57 or text[i] in ',.' and i+1<n and 48<=ord(text[i+1])<=57): i+=1
            out.append(48); continue
        if 65<=c<=90: c+=32
        if 97<=c<=122 or 0xAC00<=c<=0xD7A3 or 0x3131<=c<=0x3163: out.append(c)
        elif out[-1]!=32: out.append(32)
        i+=1
    if out[-1]!=32: out.append(32)
    return out
def jamo(cs):
    out=[]
    for c in cs:
        s=c-0xAC00
        if 0<=s<11172:
            out.append(CHO[s//588]); out.append(0x314F+s%588//28)
            if s%28: out.append(JONG[s%28])
        else: out.append(c)
    return out
def grams(cs,kind,lo,hi):
    """잇단 글자 lo~hi 개의 32비트 FNV-1a 값. kind 로 음절과 자모를 가른다. 빈칸 하나짜리는 뺀다."""
    out=[]
    for i in range(len(cs)):
        h=((2166136261^kind)*16777619)&0xFFFFFFFF
        for n in range(1,hi+1):
            if i+n>len(cs): break
            h=((h^cs[i+n-1])*16777619)&0xFFFFFFFF
            if n>=lo and not (n==1 and cs[i]==32): out.append(h)
    return out
def index(h,bits): return ((h^(h>>15))*0x9E3779B1&0xFFFFFFFF)>>(32-bits)
def features(text,bits=13,syl=(1,3),jam=(2,6)):
    cs=normalize(text); hs=grams(cs,1,*syl)+(grams(jamo(cs),2,*jam) if jam else [])
    return sorted({index(h,bits) for h in hs})
def csr(texts,bits,**k):
    import numpy as np,scipy.sparse as sp
    F=[features(t,bits,**k) for t in texts]; p=np.cumsum([0]+[len(f) for f in F]); return sp.csr_matrix((np.ones(p[-1],np.float32),np.concatenate(F).astype(np.int32) if F else [],p),shape=(len(texts),1<<bits))
# ---- 이름 자리 ----
def fnv(kind,cs):
    h=((2166136261^kind)*16777619)&0xFFFFFFFF
    for c in cs: h=((h^c)*16777619)&0xFFFFFFFF
    return h
idx=index
def clean_(text):
    """길이를 바꾸지 않는 다듬기: 소문자, 숫자는 0, 한글·영문 아닌 글자는 빈칸"""
    o=[]
    for ch in text:
        c=ord(ch)
        if 48<=c<=57: c=48
        elif 65<=c<=90: c+=32
        elif not (97<=c<=122 or 0xAC00<=c<=0xD7A3 or 0x3131<=c<=0x3163): c=32
        o.append(c)
    return o
WIN=[(-1,1),(0,1),(1,1),(-2,2),(-1,2),(0,2),(1,2),(-3,3),(-2,3),(-1,3),(0,3),(1,3),(-3,4),(-2,4),(-1,4),(0,4),(2,2),(2,3),(1,4),(-4,3),(-4,4)]  # (시작 자리, 길이)
def feats(cs,i,bits):
    n=len(cs); g=lambda k:cs[k] if 0<=k<n else 1+(k>=n); f=[idx(fnv(10+j,[g(i+a+b) for b in range(L)]),bits) for j,(a,L) in enumerate(WIN)]
    s=i
    while s>0 and cs[s-1]!=32: s-=1
    e=i
    while e<n and cs[e]!=32: e+=1
    if cs[i]!=32: f+=[idx(fnv(50,cs[s:e]),bits),idx(fnv(51,cs[s:i+1]),bits),idx(fnv(52,cs[i:e]),bits),idx(fnv(53,[min(i-s,5),min(e-i,6)]),bits)]
    # 다음 어절과 앞 어절
    k=e
    while k<n and cs[k]==32: k+=1
    z=k
    while z<n and cs[z]!=32: z+=1
    f.append(idx(fnv(54,cs[k:z]),bits)); f.append(idx(fnv(55,cs[k:min(z,k+2)]),bits))
    return f
def spans(p,t):
    """이름 안 글자가 이어진 자리. 빈칸으로 시작하거나 끝나지 않게 다듬는다."""
    out=[]; i=0
    while i<len(p):
        if p[i]:
            k=i
            while k<len(p) and p[k]: k+=1
            s=t[i:k].strip()
            if s: out.append(s)
            i=k
        else: i+=1
    return out
def path(d,sw):
    """d: 글자마다 (이름 안 점수 - 밖 점수). 안팎이 바뀔 때마다 sw 를 깎아 합이 가장 큰 길을 고른다."""
    a0,a1=0.,d[0]-sw; back=[]
    for x in d[1:]:
        b0=int(a1-sw>a0); b1=int(a1>=a0-sw); back.append((b0,b1)); a0,a1=max(a0,a1-sw),max(a1,a0-sw)+x
    s=int(a1>a0); o=[s]
    for b in reversed(back): s=b[s]; o.append(s)
    return o[::-1]
