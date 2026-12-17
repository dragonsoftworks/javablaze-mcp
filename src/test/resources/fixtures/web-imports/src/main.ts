import { BASE as ROOT, ORDERS, VERSIONED, MUTABLE, LOOP } from '@api/paths';
import * as P from './api/paths.js';
import { A, ITEMS2, ns } from '@shared';
import * as Barrel from './shared';
import { DUP, ONLY_X } from './amb';
import { FROM_A, FROM_B } from './cyc/a';
import { T } from '@amb/thing';
import { ONLY_A } from '@amb/only';
import { NOPE } from 'some-package';

const URL = ROOT + P.ORDERS;
const SELF = URL + '/self';
const ONE = ONE + '/loop';
