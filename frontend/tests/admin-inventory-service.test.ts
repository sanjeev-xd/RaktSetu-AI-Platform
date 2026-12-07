import test from 'node:test';
import assert from 'node:assert/strict';
import axios, {AxiosError, AxiosHeaders} from 'axios';
import {createAdminService} from '../src/services/adminService.ts';

type SeenRequest={method?:string;url?:string;params?:unknown};

function createRecordingClient(responseData:unknown){
  const seen:SeenRequest[]=[];
  const client=axios.create({adapter:async config=>{
    seen.push({method:config.method,url:config.url,params:config.params});
    return {data:responseData,status:200,statusText:'OK',headers:new AxiosHeaders(),config};
  }});
  return {client,seen};
}

test('Admin inventory uses the paginated Admin endpoint and maps existing display labels',async()=>{
  const apiPage={
    content:[{
      id:'adf70bf4-8e55-4eb0-a180-06e86d10142d',bloodBankName:'Verified Blood Centre',city:'Pune',
      bloodGroup:'O_NEGATIVE',component:'RBC',availableUnits:0,expiryDate:'2025-01-02',
      createdAt:'2024-12-01T10:15:30Z',updatedAt:'2024-12-02T10:15:30Z',
    }],
    page:0,size:20,totalElements:21,totalPages:2,
  };
  const {client,seen}=createRecordingClient(apiPage);
  const response=await createAdminService(client,false).inventory({page:0,size:20});

  assert.deepEqual(seen,[{method:'get',url:'/admin/inventory',params:{page:0,size:20}}]);
  assert.equal(response.page,0);
  assert.equal(response.size,20);
  assert.equal(response.totalElements,21);
  assert.equal(response.totalPages,2);
  assert.equal(response.content[0].bloodGroup,'O-');
  assert.equal(response.content[0].component,'RBC');
  assert.equal(response.content[0].availableUnits,0);
  assert.equal(response.content[0].expiryDate,'2025-01-02');
  assert.equal(response.content[0].createdAt,'2024-12-01T10:15:30Z');
});

test('Admin inventory does not fabricate records in mock mode',async()=>{
  const {client,seen}=createRecordingClient({content:[],page:0,size:20,totalElements:0,totalPages:0});
  await assert.rejects(()=>createAdminService(client,true).inventory(),/live backend/);
  assert.deepEqual(seen,[]);
});

test('Admin inventory service propagates API errors unchanged',async()=>{
  const failure=new AxiosError('Forbidden','ERR_BAD_REQUEST',undefined,undefined,{
    data:{detail:'Not authorized'},status:403,statusText:'Forbidden',headers:new AxiosHeaders(),config:{headers:new AxiosHeaders()},
  });
  const client=axios.create({adapter:async()=>{throw failure;}});
  await assert.rejects(()=>createAdminService(client,false).inventory(),error=>error===failure);
});
