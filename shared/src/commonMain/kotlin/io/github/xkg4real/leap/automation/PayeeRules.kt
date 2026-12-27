package io.github.xkg4real.leap.automation

/*
 * 결제처 이름을 종류로 나누는 말. 띄어쓰기로 구분하고, 띄어 쓰는 이름도 붙여 적고, 영문은 대문자로 적는다.
 * 한 표에 같은 말을 두 번 적지 않는다. 읽는 순서는 PayeeCategory.kt에 있다.
 */

/** 이름 전체. 다른 상호의 일부로도 쓰여 첫머리만 보고 정할 수 없는 상표와, 사용자가 직접 적을 만한 이름. */
internal val exactRules = mapOf(
    PayeeCategory.AI to
        "CHATGPT 챗GPT OPENAI CLAUDE CLAUDE.AI ANTHROPIC GEMINI PERPLEXITY MIDJOURNEY HIGGSFIELD ELEVENLABS 뤼튼 CURSOR GROK SUNO " +
        "챗지피티 클로드 제미나이 퍼플렉시티 AI",
    PayeeCategory.VIDEO to
        "넷플릭스 NETFLIX NETFLIX.COM 티빙 TVING 웨이브 WAVVE 왓챠 WATCHA 디즈니+ 디즈니플러스 DISNEYPLUS 라프텔 APPLETV+ APPLETV 애플TV+ 애플TV YOUTUBE YOUTUBEPREMIUM 유튜브프리미엄 " +
        "GOOGLEYOUTUBE TWITCH 치지직 SOOP 유튜브 넷플릭스서비시스코리아 영상 OTT 콘텐츠웨이브 DISNEY+ LAFTEL",
    PayeeCategory.MUSIC to "멜론 MELON SPOTIFY 스포티파이 지니뮤직 지니 벅스 FLO 플로 바이브 APPLEMUSIC 애플뮤직 SPOTIFYPREMIUM 스포티파이프리미엄 YOUTUBEMUSIC 유튜브뮤직 음악",
    PayeeCategory.BOOK to "리디 RIDI 예스24 YES24 알라딘 윌라 교보문고 퍼블리",
    PayeeCategory.CLOUD to
        "GOOGLEONE 구글원 ICLOUD+ ICLOUD 아이클라우드 MICROSOFT365 MICROSOFT 마이크로소프트 GITHUB NOTION 노션 ADOBE DROPBOX SLACK FIGMA CANVA " +
        "GOOGLECLOUD 구글클라우드 GOOGLEWORKSPACE AWS AMAZONWEBSERVICES RUNPOD RUNPOD.IO VERCEL CLOUDFLARE APPLE.COM/BILL 네이버마이박스 " +
        "JETBRAINS ZOOM 클라우드 VPN 도메인 호스팅 카페24 CAFE24 아이클라우드+ MS365",
    PayeeCategory.SHOPPING to
        "쿠팡 쿠팡와우 네이버플러스멤버십 네이버쇼핑 지마켓 G마켓 옥션 11번가 위메프 티몬 SSG.COM SSG 롯데온 인터파크 AMAZON ALIEXPRESS 알리익스프레스 TEMU 테무 당근 번개장터 카카오톡선물하기 " +
        "카카오선물하기 AMAZON.COM 쿠팡와우멤버십 쿠팡와우월회비 와우멤버십",
    PayeeCategory.GROCERY to "우유",
    PayeeCategory.HOME to "정수기",
    PayeeCategory.KIDS to "기저귀",
    PayeeCategory.PET to "사료",
    PayeeCategory.SPORTS to "수영 러닝",
    PayeeCategory.TRANSIT to "티머니 T-MONEY 캐시비 이즐 카카오T 코레일 KORAIL SRT 타다 우티 UBER GRAB 후불교통 택시 교통비 모바일티머니 모바일캐시비",
    PayeeCategory.TELECOM to "통신비 SK텔레콤 SKT KT LG유플러스 LGU+ SK브로드밴드 KTM모바일 인터넷요금 휴대폰요금 통신료",
    PayeeCategory.UTILITY to "전기요금 한국전력공사 한국전력 한전 가스비 도시가스 수도요금 관리비 월세 아파트관리비 지역난방공사 전기세 수도세 가스요금",
    PayeeCategory.INSURANCE to "보험료 국민건강보험공단 실비",
    PayeeCategory.FINANCE to "이자 대출이자 대출 적금 연금",
    PayeeCategory.EDUCATION to "학습지 등록금",
    PayeeCategory.GIVING to "헌금 십일조",
    PayeeCategory.TICKET to "영화",
    PayeeCategory.CONVENIENCE to "매점 구내매점 학교매점",
    // "마트"로 끝나지만 가게가 아닌 말.
    PayeeCategory.OTHER to "스마트 SMART",
)

/** 첫머리의 상표. 뒤에 지점 이름이 붙는다. */
internal val brandRules = mapOf(
    PayeeCategory.BOOK to "교보문고 영풍문고 예스24 알라딘 반디앤루니스 밀리의서재 네이버웹툰 카카오웹툰 카카오페이지",
    PayeeCategory.GAME to
        "STEAM 스팀 NINTENDO 닌텐도 PLAYSTATION 넥슨 NEXON 라이엇 RIOT 블리자드 BLIZZARD 엔씨소프트 넷마블 3POP XBOX EPICGAMES 카카오게임즈",
    PayeeCategory.TICKET to "CGV 메가박스 롯데시네마 티켓링크 멜론티켓 인터파크티켓 롯데월드 에버랜드 서울랜드 예술의전당 씨네큐 KT&G상상마당",
    PayeeCategory.SHOPPING to
        "쿠팡 지마켓 11번가 신세계백화점 롯데백화점 현대백화점 더현대 갤러리아 스타필드 롯데아울렛 현대아울렛 AK플라자 돈키호테 DONQUIJOTE NAVER QOO10 EBAY RAKUTEN 타임스퀘어 뉴코아 NC백화점 COUPANG CJ온스타일 당근마켓 G마켓 GMARKET",
    PayeeCategory.GROCERY to
        "이마트 홈플러스 롯데마트 코스트코 COSTCO 하나로마트 트레이더스 마켓컬리 컬리 KURLY 노브랜드 GS더프레시 오아시스마켓 농협 IHERB 정관장 SSG장보기 빅마켓 킴스클럽 초록마을",
    PayeeCategory.CONVENIENCE to
        "GS25 CU 세븐일레븐 7-ELEVEN 7ELEVEN 이마트24 EMART24 미니스톱 MINISTOP FAMILYMART LAWSON 스토리웨이 씨스페이스 로손 패밀리마트 씨유 코리아세븐",
    PayeeCategory.CAFE to
        "스타벅스 STARBUCKS 이디야 메가MGC 메가커피 컴포즈커피 투썸플레이스 빽다방 할리스 공차 우지커피 더벤티 매머드 파스쿠찌 커피빈 폴바셋 블루보틀 파리바게뜨 파리바게트 PARISBAGUETTE 뚜레쥬르 던킨 " +
        "배스킨라빈스 성심당 크리스피크림 설빙 PRETAMANGER 노티드 텐퍼센트 바나프레소 탐앤탐스 엔제리너스 카페 CAFE 커피 이삭토스트 토스트굿 파리크라상 메가엠지씨커피 BASKINROBBINS",
    PayeeCategory.DINING to
        "맥도날드 버거킹 롯데리아 KFC 맘스터치 노브랜드버거 써브웨이 서브웨이 본죽 김밥천국 김가네 한솥 교촌 BBQ BHC 굽네 처갓집 네네 페리카나 도미노 피자헛 7번가피자 미스터피자 한신포차 백종원 새마을식당 " +
        "홍콩반점 놀부 신전 죠스 엽기 아웃백 빕스 애슐리 역전할머니 SHAKESHACK 쉐이크쉑 ICHIRAN 고봉민 바르다김선생 원할머니 두끼 투다리 봉구스 스시로 역전우동 청년다방 포36거리 육회바른연어 둘둘치킨 " +
        "육쌈냉면 유가네 은행골",
    PayeeCategory.DELIVERY to "쿠팡이츠 배달의민족 배민 요기요 우아한형제들 땡겨요 UBEREATS 먹깨비 COUPANGEATS",
    PayeeCategory.FASHION to
        "무신사 유니클로 UNIQLO 자라 ZARA H&M 나이키 NIKE 아디다스 ADIDAS 지그재그 에이블리 29CM W컨셉 뉴발란스 스파오 SPAO 탑텐 ABC마트 ABC-MART 크림 KREAM 브랜디 COS GU " +
        "폴더 슈마커 신세계사이먼 프라다 루이비통 SHEIN 에이비씨마트",
    PayeeCategory.BEAUTY to "올리브영 OLIVEYOUNG 아리따움 이니스프리 세포라 블루클럽 준오헤어 박승철 리안헤어 미샤 토니모리 러쉬 시코르",
    PayeeCategory.HOME to "다이소 이케아 IKEA 한샘 오늘의집 한샘몰 현대리바트 모던하우스 자주 무인양품 MUJI 까사미아 일룸 시몬스 에이스침대 버터 아성다이소 한샘디자인파크",
    PayeeCategory.ELECTRONICS to "하이마트 롯데하이마트 삼성디지털프라자 삼성스토어 LG전자 베스트샵 전자랜드 애플스토어 APPLESTORE 프리스비 컴퓨존 다나와 삼성전자 샤오미 애플 APPLE",
    PayeeCategory.KIDS to "토이저러스 TOYSRUS 레고 LEGO 베이비 아가방 맘스홀릭 디즈니스토어",
    PayeeCategory.HOBBY to "아트박스 핫트랙스 모나미 인생네컷 포토이즘 하비 텐바이텐",
    PayeeCategory.PET to "펫프렌즈",
    PayeeCategory.SPORTS to "데카트론 K2 노스페이스 블랙야크 코오롱스포츠 네파 아이더 스포애니 골프존 룰루레몬 디스커버리",
    PayeeCategory.TRANSIT to "티머니 카카오T 서울교통공사 코레일 고속버스 시외버스 버스 택시 따릉이 지바이크 공항철도 SR 교통카드 KTX 카카오모빌리티",
    PayeeCategory.CAR to
        "GS칼텍스 SK에너지 S-OIL 에쓰오일 현대오일뱅크 HD현대오일뱅크 오일뱅크 쏘카 SOCAR 그린카 롯데렌터카 아마노코리아 나이스파크 타이어뱅크 한국도로공사 투루파킹 모두의주차장 하이파킹 블루핸즈 오토큐 " +
        "나이스인프라 테슬라",
    PayeeCategory.TRAVEL to
        "야놀자 여기어때 아고다 AGODA 에어비앤비 AIRBNB BOOKING.COM 부킹닷컴 호텔스닷컴 하나투어 모두투어 마이리얼트립 대한항공 아시아나 제주항공 진에어 티웨이 트립닷컴 TRIP.COM EXPEDIA " +
        "HOTEL 신라스테이 클룩 KLOOK 롯데면세점 신라면세점",
    PayeeCategory.WASH to "런드리고 세탁특공대 크린토피아 컴인워시 워시엔조이 런드리",
    PayeeCategory.TELECOM to "SK텔레콤 LG유플러스 KT SK브로드밴드 알뜰폰 LG헬로비전 U+ T월드 SKYLIFE",
    PayeeCategory.INSURANCE to "삼성화재 삼성생명 현대해상 DB손해 KB손해 메리츠화재 한화생명 교보생명 하나손해 캐롯 라이나 흥국 AIA 신한라이프",
    PayeeCategory.FINANCE to "PAYPAL WISE 업비트 빗썸 국세청 홈택스 위택스",
    PayeeCategory.EDUCATION to "클래스101 인프런 패스트캠퍼스 UDEMY COURSERA DUOLINGO 듀오링고 메가스터디 이투스 대성마이맥 해커스 에듀윌 스픽 SPEAK 말해보카 야나두 구몬 눈높이 아이스크림홈런 스마트구몬",
    PayeeCategory.GIVING to "월드비전 유니세프 UNICEF 세이브더칠드런 굿네이버스 초록우산 대한적십자",
    PayeeCategory.BUSINESS to "CJ대한통운 한진택배 로젠택배 우체국택배 오피스디포 알파문구 FACEBOOK",
    PayeeCategory.VIDEO to "애플TV APPLETV",
    PayeeCategory.MUSIC to "애플뮤직 APPLEMUSIC 유튜브뮤직 YOUTUBEMUSIC",
    PayeeCategory.CLOUD to "ADOBE 어도비 DROPBOX GITHUB MICROSOFT 마이크로소프트 애플아이클라우드 APPLEICLOUD",
)

/** 상표 뒤에 띄어 써도 상표와 다른 그림을 쓰는 곳. "이마트 주유소", "농협 은행" */
internal val separateShops = "주유소 셀프주유소 충전소 세차장 안경 안경점 안경원 약국 은행 ATM 문화센터 이자 대출이자".split(' ').toSet()

/** 흔한 낱말이기도 한 상표. 뒤에 업종이 적혀 있으면 띄어 써도 업종을 따른다. "애플 치과", "버터 베이커리" */
internal val everydayBrands = "애플 APPLE 스팀 STEAM 버터 크림 자주 폴더 하비 베이비 WISE".split(' ').toSet()

/** 끝에 붙은 업종. */
internal val endRules = mapOf(
    PayeeCategory.BOOK to "서점 책방 북스 BOOKS BOOKSTORE 문고 도서관 만화방 신문 출판사 서적 웹툰 만화",
    PayeeCategory.GAME to "PC방 피씨방 PCCAFE 피시방 오락실 게임랜드 게임즈 GAMES 보드게임카페 플레이스테이션 PC카페",
    PayeeCategory.TICKET to
        "영화관 극장 씨네마 시네마 CINEMA 박물관 미술관 뮤지엄 MUSEUM 아트홀 콘서트홀 공연장 놀이공원 아쿠아리움 동물원 뮤지엄숍 상상마당 플라네타리움 수목원 식물원 워터파크 전망대 갤러리 국악원 과학관",
    PayeeCategory.GROCERY to
        "마트 MART 슈퍼 슈퍼마켓 SUPERMARKET 정육점 축산 청과 과일 과일가게 야채가게 야채 채소 반찬 반찬가게 수산 수산시장 농산 농협 하나로마트 전통시장 시장 방앗간 떡방앗간 쌀집 상회 식자재 GROCERY " +
        "건어물 와인 와인샵 보틀샵 주류 농산물 농부마켓 식료품 정미소 GREENGROCER 직판장 식품 마켓 꿀집 와인셀러 과수원 식자재마트 곡물 두부집 김치 푸드시스템 MARKET",
    PayeeCategory.CONVENIENCE to "편의점",
    PayeeCategory.CAFE to
        "카페 커피 CAFE COFFEE ROASTERS 커피로스터스 로스터스 찻집 다방 베이커리 BAKERY 제과 제과점 빵집 브레드 베이글 BAGELS 도넛 디저트 빙수 아이스크림 케이크 떡집 토스트 와플 마카롱 쿠키 " +
        "TEA 티하우스 크로플 초콜릿 ESPRESSO 에스프레소 꽈배기 호두과자 붕어빵 과자점 오븐 DONUTS BOULANGERIE PATISSERIE 빵 차방 약과 주스바 주스 요거트 소프트콘 젤라또 브루잉 " +
        "브루잉연구소 망고스토리 스무디 베이크샵 타르트 BAKE GELATO ROASTERY",
    PayeeCategory.DINING to
        "식당 분식 포차 주점 호프 이자카야 술집 맥주 BAR PUB DINER KITCHEN RESTAURANT 키친 BISTRO 레스토랑 뷔페 국밥 해장국 감자탕 김밥 떡볶이 갈비 곱창 막창 족발 보쌈 횟집 물회 생선회 활어회 모둠회 초밥 " +
        "스시 SUSHI 찜닭 닭갈비 닭강정 통닭 치킨 CHICKEN 피자 PIZZA 순대국 순대 굴밥 도시락 반점 짜장 짬뽕 국수 냉면 밀면 칼국수 돈카츠 돈까스 돈가스 버거 BURGER 샌드위치 샐러드 브런치 파스타 스테이크 " +
        "고기 고깃집 구이 화로구이 숯불갈비 삼겹살 정육식당 한정식 백반 밥상 밥집 식탁 죽 비빔밥 해물찜 아구찜 매운탕 추어탕 설렁탕 곰탕 탕 백숙 마라탕 양꼬치 쌀국수 라멘 라면 우동 RAMEN 전골 샤브샤브 부대찌개 " +
        "찌개 두부 만두 낙지 쭈꾸미 장어 조개구이 꼬치 SHOKUDO 스낵바 푸드코트 구내식당 GRILL TACO 커리 카레 한식 중식 일식 양식 국밥집 수제버거 BAR&GRILL 와인바 식당가 손칼국수 바베큐 오뎅 " +
        "수제비 보리밥 온반 제면소 회타운 아구 참숯 쌈밥 덮밥 국수집 콩나물집 골뱅이 위스키바 한우 한우마당 닭발 오리 솥밥 제육 LP바 면옥 가든 펍 비스트로 다이닝 IZAKAYA PASTA NOODLE 분식점 음식점",
    PayeeCategory.FASHION to
        "의류 신발 슈즈 SHOES 한복대여 한복 양복점 정장 구두 가방 주얼리 금은방 귀금속 보석 시계 옷가게 편집샵 편집숍 동복 양말 모자 속옷 CLOTHING JEWELRY 안감 빈티지샵 구제 부티크 신발가게 옷 " +
        "원단상회 원단 수트 핸드메이드가방 안경테 OUTFITTERS BOUTIQUE",
    PayeeCategory.BEAUTY to "미용실 헤어 헤어샵 헤어스타일 HAIR 네일 NAIL 바버샵 이발소 이용원 뷰티 에스테틱 왁싱 화장품 속눈썹 미용 SALON 스파 마사지 사우나 찜질방 목욕탕 타투 퍼퓸 향수",
    PayeeCategory.HOME to
        "가구 조명 철물 철물점 인테리어 꽃집 플라워 화원 농원 침구 이불 이불가게 커튼 카펫 벽지 그릇 주방 주방용품 생활용품 잡화점 FLOWER FURNITURE 블라인드 꽃 원예 페인트 타일 리빙 리빙샵 리빙숍 배관설비 " +
        "설비 책상 집수리 도배 보일러 비누 캔들 가구점",
    PayeeCategory.ELECTRONICS to "전자 전자랜드 컴퓨터 휴대폰 수리점 서비스센터 카메라 ELECTRONICS 전기 전파사 프린터 가전 폰케이스 폰 핸드폰",
    PayeeCategory.KIDS to "키즈카페 완구 장난감 토이 TOYS 소아용품 키즈 어린이집 베이비",
    PayeeCategory.PET to "동물병원 펫샵 애견 애견미용 애견카페 펫 수족관 동물메디컬센터",
    PayeeCategory.HOBBY to
        "문구 문구사 문방구 사진관 스튜디오 공방 화방 완구문구 노래방 코인노래연습장 노래연습장 당구장 만화카페 방탈출 방탈출카페 인생네컷 포토 악기 CAMERA CAMERASUPPLY 전시장 레코드 RECORDS 소품샵 " +
        "합주실 소품 필름 굿즈 뜨개 도예 문구점",
    PayeeCategory.SPORTS to
        "스포츠 헬스 헬스장 휘트니스 피트니스 FITNESS GYM 짐 체육관 필라테스 요가 YOGA 골프연습장 골프장 골프 컨트리클럽 볼링장 수영장 테니스장 클라이밍 서프샵 서핑샵 자전거 바이크샵 스키장 탁구장 등산복 " +
        "아웃도어 태권도 낚시 낚시터 댄스 SURFSHOP 러닝샵 런닝샵 서프 라켓",
    PayeeCategory.TRANSIT to "교통공사 철도공사",
    PayeeCategory.CAR to "주유소 충전소 주차장 세차장 카센터 정비소 공업사 타이어 모터스 자동차 렌터카 렌트카 휴게소 파킹 PARKING 셀프세차 오토바이 전기차충전 하이패스 주차 카워시",
    PayeeCategory.TRAVEL to
        "호텔 HOTEL 모텔 펜션 리조트 RESORT 게스트하우스 여행사 항공 AIRLINES AIR 투어 TOUR TRAVEL HOSTEL INN 민박 캠핑장 면세점 글램핑 여관 한옥스테이 스테이 산장 풀빌라",
    PayeeCategory.HEALTH to
        "약국 의원 병원 치과 한의원 한방병원 메디컬 클리닉 CLINIC PHARMACY 안과 피부과 내과 이비인후과 정형외과 보건소 산후조리원 안경원 안경 안경점 콘택트 렌즈 보청기 의학과 산부인과 소아과 소아청소년과 비뇨기과 신경과 외과 건강관리협회",
    PayeeCategory.WASH to "세탁소 세탁 빨래방 코인워시 코인빨래방 워시 크리닝 클리닝 LAUNDRY CLEANERS 수선집 수선 청소",
    PayeeCategory.UTILITY to "관리사무소 아파트 도시가스 부동산 공인중개사 자산관리 상하수도 주민센터 오피스텔 고시원 원룸 수도사업소 가스공사 빌라 관리비 월세 임대료 전기요금 전기세 수도요금 수도세 가스요금 가스비 가스",
    PayeeCategory.INSURANCE to "보험 생명 화재 손해보험 생명보험 INSURANCE 해상 보험료",
    PayeeCategory.FINANCE to "은행 증권 캐피탈 저축은행 신용협동조합 새마을금고 BANK 환전소 ATM 대출이자 장학재단 신용보증재단",
    PayeeCategory.EDUCATION to "학원 교습소 어학원 독서실 스터디카페 스터디룸 공부방 과외 유치원 대학교 학교 ACADEMY SCHOOL 클래스 아카데미 운전학원 문화센터",
    PayeeCategory.GIVING to "교회 성당 사찰 재단 후원금 기부금 복지재단 월드비전 유니세프 동호회 협회 동문회 동창회 산악회 선교회",
    PayeeCategory.BUSINESS to "인쇄 인쇄소 복사 법무사 법률사무소 세무사 세무회계 택배 우체국 퀵서비스 물류 상사 산업 공구 공유오피스 간판 포장 사무기기 SUPPLY 노무법인 특허법인",
    // 다른 업종의 말로 끝나지만(타일, 렌즈, 폰) 업종은 알 수 없는 말.
    PayeeCategory.OTHER to "스타일 프렌즈 쿠폰 이삿짐 REPAIR 라스베가스 문화재단",
    PayeeCategory.SHOPPING to "백화점",
    PayeeCategory.TELECOM to "통신비 통신료 통신요금 이동통신 휴대폰요금 핸드폰요금 휴대전화요금 휴대폰요금제 핸드폰요금제 인터넷요금 인터넷 모바일",
)

/** 어디에 있어도 업종을 알 수 있는 말. */
internal val wordRules = mapOf(
    PayeeCategory.BOOK to "서점 책방 문고 BOOK BUCHHANDLUNG 웹툰 전자책",
    PayeeCategory.GAME to "PC방 게임",
    PayeeCategory.TICKET to "공연 티켓 박물관 미술관 전시회 MUSEU 웨이브파크 영화관 영화표",
    PayeeCategory.GROCERY to "정육 과일 야채 농산 축산 수산 식품 와인 꿀집",
    PayeeCategory.CAFE to "커피 카페 COFFEE CAFE 베이커리 BAKERY 베이글 디저트 빵 로스터 도넛 BOULANGERIE ROASTERS 토스트 요거트 아이스크림",
    PayeeCategory.DINING to
        "식당 분식 떡볶이 국밥 치킨 피자 김밥 포차 주점 갈비 곱창 국수 버거 BURGER PIZZA 해장국 족발 초밥 돈까스 돈가스 고기 BISTRO KITCHEN RESTAURANT 밥상 막걸리 술집 뚝배기 냉면 DINER " +
        "SHOKUDO 수제비 참숯 아구 콩나물집 콩나루 회타운 위스키",
    PayeeCategory.FASHION to "의류 슈즈 패션 주얼리 FASHION JEWEL",
    PayeeCategory.BEAUTY to "헤어 네일 뷰티 미용 HAIR BEAUTY SKIN",
    PayeeCategory.HOME to "플라워 가구 인테리어 꽃집 꽃배달 화원 카펫 배관 리빙",
    PayeeCategory.ELECTRONICS to "전자 컴퓨터 휴대폰 가전 폰케이스",
    PayeeCategory.KIDS to "키즈 유아 베이비 장난감 어린이",
    PayeeCategory.PET to "애견 애묘 반려 펫 강아지 고양이",
    PayeeCategory.HOBBY to "문구 사진 공방 PHOTO 합주 소품",
    PayeeCategory.SPORTS to "골프 헬스 필라테스 요가 피트니스 GOLF",
    PayeeCategory.CAR to "주유소 주차 세차 타이어 모터스 휴게소 충전소 PARKING",
    PayeeCategory.TRAVEL to "호텔 HOTEL 펜션 리조트 여행 TRAVEL HOSTEL",
    PayeeCategory.HEALTH to "약국 치과 의원 병원 메디 DRUG PHARMA",
    PayeeCategory.WASH to "세탁 빨래 워시",
    PayeeCategory.TELECOM to "통신비 통신요금 이동통신",
    PayeeCategory.UTILITY to "관리비 전기요금 수도요금 임대료 월세 도시가스 가스요금",
    PayeeCategory.INSURANCE to "보험",
    PayeeCategory.FINANCE to "세금 지방세 수수료 연회비",
    PayeeCategory.EDUCATION to "학원 스터디 코딩 이러닝 E러닝",
    PayeeCategory.GIVING to "후원 기부 교회 회비",
)
