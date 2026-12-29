"""사람이 붙인 코드가 그대로 맞는 변형: 띄어쓰기를 없앤 문장, 이름을 처음 보는 이름으로 바꾼 문장. 이름의 생김새가 아니라 둘레 말로 코드를 고르게 한다."""
import numpy as np; from common import CODES
NAMED={c for c in CODES if c.startswith('item_') or c in ('shop_amount','cancel_how')}      # 이름이 무엇이든 코드가 같은 것
HEAD='한 새 참 바른 초록 푸른 하나 모던 더 온 별 해 달 큰 작은 두리 나래 가온 동네 서울 부산 강남 행복 사랑 으뜸 제일 골든 스마트 그린 블루 레드 해피 굿 탑 올 퍼스트 스타 마이 이지'.split()
TAIL='마트 카페 치킨 약국 학원 헬스 렌탈 케어 클럽 플러스 몰 분식 세탁소 보험 통신 페이 뮤직 북스 푸드 식당 의원 치과 미용실 문구 서점 스터디카페 당구장 노래방 피시방 골프 캠핑 펫샵 꽃집 빵집 정육점 세차장 독서실 게임 웹툰 드라이브 클라우드 디자인 신문 도시락 샐러드 생수 영양제 주차장 후원 피트니스 어학원 티비 라이프 멤버십 안경 가구 여행사 택배'.split()
SYL=[chr(c) for c in range(0xAC00,0xD7A4) if (c-0xAC00)%28 in (0,1,4,8,16,17,21) and (c-0xAC00)%588//28 in (0,1,4,5,6,8,13,18,20) and (c-0xAC00)//588 not in (1,4,8,10,13)]
def fake(rng):
    z=rng.random(); p=lambda x:x[int(rng.integers(len(x)))]
    if z<.4: return p(HEAD)+p(TAIL)
    if z<.55: return ''.join(p(SYL) for _ in range(int(rng.integers(1,3))))+p(TAIL)
    return ''.join(p(SYL) for _ in range(int(rng.integers(2,6))))
def variants(R,k=2,seed=9):
    """[(원래 줄 번호, 새 문장)]"""
    rng=np.random.default_rng(seed); out=[]
    for i,r in enumerate(R):
        if ' ' in r[2]: out.append((i,r[2].replace(' ','')))
        if r[4] and r[3] in NAMED:
            for _ in range(k):
                s=r[2]
                for n in r[4]: s=s.replace(n,fake(rng),1)
                out.append((i,s if rng.random()<.8 else s.replace(' ','')))
    return out
