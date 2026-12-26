package cn.lingxi.companion;

// Private address check for the separate vision camera feature.
final class CallConnection {
 static boolean privateIp(String ip){if(ip==null||!ip.matches("(10\\.\\d+\\.\\d+\\.\\d+|192\\.168\\.\\d+\\.\\d+|172\\.(1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+)"))return false;for(String s:ip.split("\\.")){int n=Integer.parseInt(s);if(n>255||!String.valueOf(n).equals(s))return false;}return true;}
}
