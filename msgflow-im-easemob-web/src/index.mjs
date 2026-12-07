import {ChatClient,ChatManager} from 'easemob-websdk';
import {createEasemobRefresh} from './adapter.mjs';

/** 由产品组合根显式启用；调用方负责提供已认证的短期用户凭据。 */
export function createEasemobRefreshAdapter(options){return createEasemobRefresh({...options,sdk:{ChatClient,ChatManager}});}
