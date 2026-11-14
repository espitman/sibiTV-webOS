'use strict';
const Service=require('webos-service'),mdns=require('./mdns');
const service=new Service('com.sibitv.watch.discovery');let inFlight=null;
service.register('discover',function(message){if(!inFlight)inFlight=mdns.discover(3000).finally(()=>{inFlight=null});inFlight.then(result=>message.respond({returnValue:true,...result})).catch(()=>message.respond({returnValue:false,errorCode:1,errorText:'Local network discovery is unavailable'}))});
