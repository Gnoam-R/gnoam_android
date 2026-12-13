package com.roh.my;

import com.roh.my.IResultCallback;
import com.roh.my.ServerInfo;

interface IMyAidlInterface {
   // 동기 호출: 서버가 결과를 돌려줄 때까지 "호출한 스레드"가 블록된다.
   int add(int n1, int n2);

   // Parcelable 반환: 서버 프로세스의 pid 를 받아 정말 다른 프로세스인지 확인한다.
   ServerInfo getServerInfo();

   // 서버 → 클라이언트 방향 호출을 위한 콜백 등록/해제
   void registerCallback(IResultCallback cb);
   void unregisterCallback(IResultCallback cb);

   // oneway: 호출 즉시 반환된다(반환값 불가). 결과는 IResultCallback 으로 받는다.
   oneway void addAsync(int n1, int n2);
}
