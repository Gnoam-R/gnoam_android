package com.roh.my;

// 서버가 클라이언트를 호출할 때 서버 스레드가 막히지 않도록 oneway 로 선언한다.
oneway interface IResultCallback {
   void onResult(int n1, int n2, int result);
}
