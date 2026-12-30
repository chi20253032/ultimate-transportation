(() => {
  var __create = Object.create;
  var __defProp = Object.defineProperty;
  var __getOwnPropDesc = Object.getOwnPropertyDescriptor;
  var __getOwnPropNames = Object.getOwnPropertyNames;
  var __getProtoOf = Object.getPrototypeOf;
  var __hasOwnProp = Object.prototype.hasOwnProperty;
  var __commonJS = (cb, mod) => function __require() {
    try {
      return mod || (0, cb[__getOwnPropNames(cb)[0]])((mod = { exports: {} }).exports, mod), mod.exports;
    } catch (e) {
      throw mod = 0, e;
    }
  };
  var __copyProps = (to, from, except, desc) => {
    if (from && typeof from === "object" || typeof from === "function") {
      for (let key of __getOwnPropNames(from))
        if (!__hasOwnProp.call(to, key) && key !== except)
          __defProp(to, key, { get: () => from[key], enumerable: !(desc = __getOwnPropDesc(from, key)) || desc.enumerable });
    }
    return to;
  };
  var __toESM = (mod, isNodeMode, target) => (target = mod != null ? __create(__getProtoOf(mod)) : {}, __copyProps(
    // If the importer is in node compatibility mode or this is not an ESM
    // file that has been converted to a CommonJS file using a Babel-
    // compatible transform (i.e. "__esModule" has not been set), then set
    // "default" to the CommonJS "module.exports" for node compatibility.
    isNodeMode || !mod || !mod.__esModule ? __defProp(target, "default", { value: mod, enumerable: true }) : target,
    mod
  ));

  // node_modules/react/cjs/react.production.min.js
  var require_react_production_min = __commonJS({
    "node_modules/react/cjs/react.production.min.js"(exports) {
      "use strict";
      var l = /* @__PURE__ */ Symbol.for("react.element");
      var n = /* @__PURE__ */ Symbol.for("react.portal");
      var p = /* @__PURE__ */ Symbol.for("react.fragment");
      var q = /* @__PURE__ */ Symbol.for("react.strict_mode");
      var r = /* @__PURE__ */ Symbol.for("react.profiler");
      var t = /* @__PURE__ */ Symbol.for("react.provider");
      var u = /* @__PURE__ */ Symbol.for("react.context");
      var v = /* @__PURE__ */ Symbol.for("react.forward_ref");
      var w = /* @__PURE__ */ Symbol.for("react.suspense");
      var x = /* @__PURE__ */ Symbol.for("react.memo");
      var y = /* @__PURE__ */ Symbol.for("react.lazy");
      var z = Symbol.iterator;
      function A(a) {
        if (null === a || "object" !== typeof a) return null;
        a = z && a[z] || a["@@iterator"];
        return "function" === typeof a ? a : null;
      }
      var B = { isMounted: function() {
        return false;
      }, enqueueForceUpdate: function() {
      }, enqueueReplaceState: function() {
      }, enqueueSetState: function() {
      } };
      var C = Object.assign;
      var D = {};
      function E(a, b, e) {
        this.props = a;
        this.context = b;
        this.refs = D;
        this.updater = e || B;
      }
      E.prototype.isReactComponent = {};
      E.prototype.setState = function(a, b) {
        if ("object" !== typeof a && "function" !== typeof a && null != a) throw Error("setState(...): takes an object of state variables to update or a function which returns an object of state variables.");
        this.updater.enqueueSetState(this, a, b, "setState");
      };
      E.prototype.forceUpdate = function(a) {
        this.updater.enqueueForceUpdate(this, a, "forceUpdate");
      };
      function F() {
      }
      F.prototype = E.prototype;
      function G(a, b, e) {
        this.props = a;
        this.context = b;
        this.refs = D;
        this.updater = e || B;
      }
      var H = G.prototype = new F();
      H.constructor = G;
      C(H, E.prototype);
      H.isPureReactComponent = true;
      var I = Array.isArray;
      var J = Object.prototype.hasOwnProperty;
      var K = { current: null };
      var L = { key: true, ref: true, __self: true, __source: true };
      function M(a, b, e) {
        var d, c = {}, k = null, h = null;
        if (null != b) for (d in void 0 !== b.ref && (h = b.ref), void 0 !== b.key && (k = "" + b.key), b) J.call(b, d) && !L.hasOwnProperty(d) && (c[d] = b[d]);
        var g = arguments.length - 2;
        if (1 === g) c.children = e;
        else if (1 < g) {
          for (var f = Array(g), m = 0; m < g; m++) f[m] = arguments[m + 2];
          c.children = f;
        }
        if (a && a.defaultProps) for (d in g = a.defaultProps, g) void 0 === c[d] && (c[d] = g[d]);
        return { $$typeof: l, type: a, key: k, ref: h, props: c, _owner: K.current };
      }
      function N(a, b) {
        return { $$typeof: l, type: a.type, key: b, ref: a.ref, props: a.props, _owner: a._owner };
      }
      function O(a) {
        return "object" === typeof a && null !== a && a.$$typeof === l;
      }
      function escape(a) {
        var b = { "=": "=0", ":": "=2" };
        return "$" + a.replace(/[=:]/g, function(a2) {
          return b[a2];
        });
      }
      var P = /\/+/g;
      function Q(a, b) {
        return "object" === typeof a && null !== a && null != a.key ? escape("" + a.key) : b.toString(36);
      }
      function R(a, b, e, d, c) {
        var k = typeof a;
        if ("undefined" === k || "boolean" === k) a = null;
        var h = false;
        if (null === a) h = true;
        else switch (k) {
          case "string":
          case "number":
            h = true;
            break;
          case "object":
            switch (a.$$typeof) {
              case l:
              case n:
                h = true;
            }
        }
        if (h) return h = a, c = c(h), a = "" === d ? "." + Q(h, 0) : d, I(c) ? (e = "", null != a && (e = a.replace(P, "$&/") + "/"), R(c, b, e, "", function(a2) {
          return a2;
        })) : null != c && (O(c) && (c = N(c, e + (!c.key || h && h.key === c.key ? "" : ("" + c.key).replace(P, "$&/") + "/") + a)), b.push(c)), 1;
        h = 0;
        d = "" === d ? "." : d + ":";
        if (I(a)) for (var g = 0; g < a.length; g++) {
          k = a[g];
          var f = d + Q(k, g);
          h += R(k, b, e, f, c);
        }
        else if (f = A(a), "function" === typeof f) for (a = f.call(a), g = 0; !(k = a.next()).done; ) k = k.value, f = d + Q(k, g++), h += R(k, b, e, f, c);
        else if ("object" === k) throw b = String(a), Error("Objects are not valid as a React child (found: " + ("[object Object]" === b ? "object with keys {" + Object.keys(a).join(", ") + "}" : b) + "). If you meant to render a collection of children, use an array instead.");
        return h;
      }
      function S(a, b, e) {
        if (null == a) return a;
        var d = [], c = 0;
        R(a, d, "", "", function(a2) {
          return b.call(e, a2, c++);
        });
        return d;
      }
      function T(a) {
        if (-1 === a._status) {
          var b = a._result;
          b = b();
          b.then(function(b2) {
            if (0 === a._status || -1 === a._status) a._status = 1, a._result = b2;
          }, function(b2) {
            if (0 === a._status || -1 === a._status) a._status = 2, a._result = b2;
          });
          -1 === a._status && (a._status = 0, a._result = b);
        }
        if (1 === a._status) return a._result.default;
        throw a._result;
      }
      var U = { current: null };
      var V = { transition: null };
      var W = { ReactCurrentDispatcher: U, ReactCurrentBatchConfig: V, ReactCurrentOwner: K };
      function X() {
        throw Error("act(...) is not supported in production builds of React.");
      }
      exports.Children = { map: S, forEach: function(a, b, e) {
        S(a, function() {
          b.apply(this, arguments);
        }, e);
      }, count: function(a) {
        var b = 0;
        S(a, function() {
          b++;
        });
        return b;
      }, toArray: function(a) {
        return S(a, function(a2) {
          return a2;
        }) || [];
      }, only: function(a) {
        if (!O(a)) throw Error("React.Children.only expected to receive a single React element child.");
        return a;
      } };
      exports.Component = E;
      exports.Fragment = p;
      exports.Profiler = r;
      exports.PureComponent = G;
      exports.StrictMode = q;
      exports.Suspense = w;
      exports.__SECRET_INTERNALS_DO_NOT_USE_OR_YOU_WILL_BE_FIRED = W;
      exports.act = X;
      exports.cloneElement = function(a, b, e) {
        if (null === a || void 0 === a) throw Error("React.cloneElement(...): The argument must be a React element, but you passed " + a + ".");
        var d = C({}, a.props), c = a.key, k = a.ref, h = a._owner;
        if (null != b) {
          void 0 !== b.ref && (k = b.ref, h = K.current);
          void 0 !== b.key && (c = "" + b.key);
          if (a.type && a.type.defaultProps) var g = a.type.defaultProps;
          for (f in b) J.call(b, f) && !L.hasOwnProperty(f) && (d[f] = void 0 === b[f] && void 0 !== g ? g[f] : b[f]);
        }
        var f = arguments.length - 2;
        if (1 === f) d.children = e;
        else if (1 < f) {
          g = Array(f);
          for (var m = 0; m < f; m++) g[m] = arguments[m + 2];
          d.children = g;
        }
        return { $$typeof: l, type: a.type, key: c, ref: k, props: d, _owner: h };
      };
      exports.createContext = function(a) {
        a = { $$typeof: u, _currentValue: a, _currentValue2: a, _threadCount: 0, Provider: null, Consumer: null, _defaultValue: null, _globalName: null };
        a.Provider = { $$typeof: t, _context: a };
        return a.Consumer = a;
      };
      exports.createElement = M;
      exports.createFactory = function(a) {
        var b = M.bind(null, a);
        b.type = a;
        return b;
      };
      exports.createRef = function() {
        return { current: null };
      };
      exports.forwardRef = function(a) {
        return { $$typeof: v, render: a };
      };
      exports.isValidElement = O;
      exports.lazy = function(a) {
        return { $$typeof: y, _payload: { _status: -1, _result: a }, _init: T };
      };
      exports.memo = function(a, b) {
        return { $$typeof: x, type: a, compare: void 0 === b ? null : b };
      };
      exports.startTransition = function(a) {
        var b = V.transition;
        V.transition = {};
        try {
          a();
        } finally {
          V.transition = b;
        }
      };
      exports.unstable_act = X;
      exports.useCallback = function(a, b) {
        return U.current.useCallback(a, b);
      };
      exports.useContext = function(a) {
        return U.current.useContext(a);
      };
      exports.useDebugValue = function() {
      };
      exports.useDeferredValue = function(a) {
        return U.current.useDeferredValue(a);
      };
      exports.useEffect = function(a, b) {
        return U.current.useEffect(a, b);
      };
      exports.useId = function() {
        return U.current.useId();
      };
      exports.useImperativeHandle = function(a, b, e) {
        return U.current.useImperativeHandle(a, b, e);
      };
      exports.useInsertionEffect = function(a, b) {
        return U.current.useInsertionEffect(a, b);
      };
      exports.useLayoutEffect = function(a, b) {
        return U.current.useLayoutEffect(a, b);
      };
      exports.useMemo = function(a, b) {
        return U.current.useMemo(a, b);
      };
      exports.useReducer = function(a, b, e) {
        return U.current.useReducer(a, b, e);
      };
      exports.useRef = function(a) {
        return U.current.useRef(a);
      };
      exports.useState = function(a) {
        return U.current.useState(a);
      };
      exports.useSyncExternalStore = function(a, b, e) {
        return U.current.useSyncExternalStore(a, b, e);
      };
      exports.useTransition = function() {
        return U.current.useTransition();
      };
      exports.version = "18.3.1";
    }
  });

  // node_modules/react/index.js
  var require_react = __commonJS({
    "node_modules/react/index.js"(exports, module) {
      "use strict";
      if (true) {
        module.exports = require_react_production_min();
      } else {
        module.exports = null;
      }
    }
  });

  // node_modules/@react-facet/core/dist/types.js
  var require_types = __commonJS({
    "node_modules/@react-facet/core/dist/types.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.NO_VALUE = exports.isFacet = exports.FACET_FACTORY = void 0;
      exports.FACET_FACTORY = /* @__PURE__ */ Symbol("facet-factory");
      var isFacet = (value) => {
        return value !== null && value !== void 0 && value.observe !== void 0 && value.get !== void 0;
      };
      exports.isFacet = isFacet;
      exports.NO_VALUE = /* @__PURE__ */ Symbol.for("NoValue");
    }
  });

  // node_modules/@react-facet/core/dist/createEqualityChecks.js
  var require_createEqualityChecks = __commonJS({
    "node_modules/@react-facet/core/dist/createEqualityChecks.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.createOptionalValueEqualityCheck = exports.createObjectWithKeySpecificEqualityCheck = exports.createUniformArrayEqualityCheck = exports.createUniformObjectEqualityCheck = exports.createNullableEqualityCheck = void 0;
      var types_1 = require_types();
      var createNullableEqualityCheck = (comparator) => {
        const check = comparator();
        let previous = types_1.NO_VALUE;
        return (value) => {
          if (value === void 0 || value === null || previous === void 0 || previous === null) {
            if (value !== previous) {
              previous = value;
              return false;
            } else {
              return true;
            }
          }
          previous = value;
          return check(value);
        };
      };
      exports.createNullableEqualityCheck = createNullableEqualityCheck;
      var createUniformObjectEqualityCheck = (comparator) => () => {
        const previous = {};
        let previousKeys = /* @__PURE__ */ new Set();
        let initialized = false;
        return (current) => {
          var _a;
          let isEquals = true;
          for (const key in current) {
            if (!(key in previous)) {
              previous[key] = comparator();
            }
            if (!((_a = previous[key]) === null || _a === void 0 ? void 0 : _a.call(previous, current[key]))) {
              isEquals = false;
            }
            previousKeys.delete(key);
          }
          if (previousKeys.size > 0) {
            for (const key of previousKeys) {
              delete previous[key];
            }
            isEquals = false;
          }
          previousKeys = /* @__PURE__ */ new Set();
          for (const key in current) {
            previousKeys.add(key);
          }
          if (!initialized) {
            initialized = true;
            return false;
          }
          return isEquals;
        };
      };
      exports.createUniformObjectEqualityCheck = createUniformObjectEqualityCheck;
      var createUniformArrayEqualityCheck = (comparator) => () => {
        const previous = [];
        let initialized = false;
        return (current) => {
          var _a, _b;
          const longestLength = Math.max((_a = previous === null || previous === void 0 ? void 0 : previous.length) !== null && _a !== void 0 ? _a : 0, (_b = current === null || current === void 0 ? void 0 : current.length) !== null && _b !== void 0 ? _b : 0);
          let isEquals = true;
          for (let i = 0; i < longestLength; i++) {
            if (previous[i] === void 0) {
              previous[i] = comparator();
            }
            if (!previous[i](current[i])) {
              isEquals = false;
            }
          }
          if (!initialized) {
            initialized = true;
            return false;
          }
          return isEquals;
        };
      };
      exports.createUniformArrayEqualityCheck = createUniformArrayEqualityCheck;
      var createObjectWithKeySpecificEqualityCheck = (comparators) => () => {
        const initializingComparators = {};
        for (const key in comparators) {
          initializingComparators[key] = comparators[key]();
        }
        const initializedComparators = initializingComparators;
        return (current) => {
          let isEqual = true;
          for (const key in current) {
            if (!initializedComparators[key](current[key])) {
              isEqual = false;
            }
          }
          return isEqual;
        };
      };
      exports.createObjectWithKeySpecificEqualityCheck = createObjectWithKeySpecificEqualityCheck;
      var createOptionalValueEqualityCheck = (comparator) => () => {
        let previousWasNullish = true;
        let initializedComparator = comparator();
        return (current) => {
          if (current === void 0 || current === null) {
            if (previousWasNullish) {
              return true;
            }
            initializedComparator = comparator();
            previousWasNullish = true;
            return false;
          }
          previousWasNullish = false;
          return initializedComparator(current);
        };
      };
      exports.createOptionalValueEqualityCheck = createOptionalValueEqualityCheck;
    }
  });

  // node_modules/@react-facet/core/dist/equalityChecks.js
  var require_equalityChecks = __commonJS({
    "node_modules/@react-facet/core/dist/equalityChecks.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.defaultEqualityCheck = exports.nullableShallowArrayEqualityCheck = exports.nullableShallowObjectArrayEqualityCheck = exports.nullableShallowObjectEqualityCheck = exports.shallowArrayEqualityCheck = exports.shallowObjectArrayEqualityCheck = exports.shallowObjectEqualityCheck = exports.strictEqualityCheck = void 0;
      var createEqualityChecks_1 = require_createEqualityChecks();
      var types_1 = require_types();
      var strictEqualityCheck = () => {
        let previous = types_1.NO_VALUE;
        return (current) => {
          if (previous !== current) {
            previous = current;
            return false;
          }
          return true;
        };
      };
      exports.strictEqualityCheck = strictEqualityCheck;
      exports.shallowObjectEqualityCheck = (0, createEqualityChecks_1.createUniformObjectEqualityCheck)(exports.strictEqualityCheck);
      exports.shallowObjectArrayEqualityCheck = (0, createEqualityChecks_1.createUniformArrayEqualityCheck)(exports.shallowObjectEqualityCheck);
      exports.shallowArrayEqualityCheck = (0, createEqualityChecks_1.createUniformArrayEqualityCheck)(exports.strictEqualityCheck);
      var nullableShallowObjectEqualityCheck = () => (0, createEqualityChecks_1.createNullableEqualityCheck)((0, createEqualityChecks_1.createUniformObjectEqualityCheck)(exports.strictEqualityCheck));
      exports.nullableShallowObjectEqualityCheck = nullableShallowObjectEqualityCheck;
      var nullableShallowObjectArrayEqualityCheck = () => (0, createEqualityChecks_1.createNullableEqualityCheck)((0, createEqualityChecks_1.createUniformArrayEqualityCheck)(exports.shallowObjectEqualityCheck));
      exports.nullableShallowObjectArrayEqualityCheck = nullableShallowObjectArrayEqualityCheck;
      var nullableShallowArrayEqualityCheck = () => (0, createEqualityChecks_1.createNullableEqualityCheck)((0, createEqualityChecks_1.createUniformArrayEqualityCheck)(exports.strictEqualityCheck));
      exports.nullableShallowArrayEqualityCheck = nullableShallowArrayEqualityCheck;
      var defaultEqualityCheck = () => {
        let previous = types_1.NO_VALUE;
        return (current) => {
          const typeofValue = typeof current;
          if (!(typeofValue === "number" || typeofValue === "string" || typeofValue === "boolean" || current === null || current === void 0)) {
            return false;
          }
          if (current !== previous) {
            previous = current;
            return false;
          }
          return true;
        };
      };
      exports.defaultEqualityCheck = defaultEqualityCheck;
    }
  });

  // node_modules/@react-facet/core/dist/scheduler.js
  var require_scheduler = __commonJS({
    "node_modules/@react-facet/core/dist/scheduler.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.batchTransition = exports.batch = exports.cancelScheduledTask = exports.scheduleTask = void 0;
      var isWithinTransition = false;
      var batchId = 0;
      var taskQueue = [];
      var transitionTaskQueue = [];
      var scheduleTask = (task) => {
        if (batchId === 0) {
          task();
          return;
        }
        if (!task.scheduled) {
          task.scheduled = true;
          if (isWithinTransition) {
            transitionTaskQueue.push(task);
          } else {
            taskQueue.push(task);
          }
        }
      };
      exports.scheduleTask = scheduleTask;
      var cancelScheduledTask = (task) => {
        task.scheduled = false;
      };
      exports.cancelScheduledTask = cancelScheduledTask;
      var batch = (b) => {
        batchId += 1;
        try {
          b();
          if (batchId === 1) {
            flushTasks();
          }
        } finally {
          batchId -= 1;
        }
      };
      exports.batch = batch;
      var batchTransition = (b) => {
        const isRootTransition = !isWithinTransition;
        isWithinTransition = true;
        batchId += 1;
        try {
          b();
          if (batchId === 1 || isRootTransition) {
            flushTasks();
          }
        } finally {
          if (isRootTransition) {
            isWithinTransition = false;
          }
          batchId -= 1;
        }
      };
      exports.batchTransition = batchTransition;
      var flushTasks = () => {
        do {
          const taskQueueCopy = isWithinTransition ? transitionTaskQueue : taskQueue;
          if (isWithinTransition) {
            transitionTaskQueue = [];
          } else {
            taskQueue = [];
          }
          try {
            for (let index = 0; index < taskQueueCopy.length; index++) {
              const task = taskQueueCopy[index];
              if (task.scheduled) {
                task.scheduled = false;
                task();
              }
            }
          } catch (e) {
            for (let index = 0; index < taskQueueCopy.length; index++) {
              const task = taskQueueCopy[index];
              task.scheduled = false;
            }
            if (isWithinTransition) {
              transitionTaskQueue = [];
            } else {
              taskQueue = [];
            }
            throw e;
          }
        } while ((isWithinTransition ? transitionTaskQueue : taskQueue).length > 0);
      };
    }
  });

  // node_modules/@react-facet/core/dist/mapFacets/mapIntoObserveArray.js
  var require_mapIntoObserveArray = __commonJS({
    "node_modules/@react-facet/core/dist/mapFacets/mapIntoObserveArray.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.mapIntoObserveArray = void 0;
      var scheduler_1 = require_scheduler();
      var equalityChecks_1 = require_equalityChecks();
      var types_1 = require_types();
      function mapIntoObserveArray(facets, fn, equalityCheck) {
        return (listener) => {
          let currentValue = types_1.NO_VALUE;
          const checker = equalityCheck === null || equalityCheck === void 0 ? void 0 : equalityCheck();
          const dependencyValues = facets.map(() => types_1.NO_VALUE);
          let hasAllDependencies = false;
          const task = checker === void 0 ? () => {
            hasAllDependencies = hasAllDependencies || dependencyValues.every((value) => value !== types_1.NO_VALUE);
            if (!hasAllDependencies)
              return;
            const result = fn(...dependencyValues);
            if (result === types_1.NO_VALUE)
              return;
            listener(result);
          } : equalityCheck === equalityChecks_1.defaultEqualityCheck ? () => {
            hasAllDependencies = hasAllDependencies || dependencyValues.every((value) => value !== types_1.NO_VALUE);
            if (!hasAllDependencies)
              return;
            const result = fn(...dependencyValues);
            if (result === types_1.NO_VALUE)
              return;
            const typeofValue = typeof currentValue;
            if ((typeofValue === "number" || typeofValue === "string" || typeofValue === "boolean" || currentValue === null || currentValue === void 0) && currentValue === result) {
              return;
            }
            currentValue = result;
            listener(result);
          } : () => {
            hasAllDependencies = hasAllDependencies || dependencyValues.every((value) => value !== types_1.NO_VALUE);
            if (!hasAllDependencies)
              return;
            const result = fn(...dependencyValues);
            if (result === types_1.NO_VALUE)
              return;
            if (checker(result))
              return;
            listener(result);
          };
          const subscriptions = facets.map((facet, index) => {
            return facet.observe((value) => {
              dependencyValues[index] = value;
              if (hasAllDependencies) {
                (0, scheduler_1.scheduleTask)(task);
              } else {
                task();
              }
            });
          });
          return () => {
            (0, scheduler_1.cancelScheduledTask)(task);
            subscriptions.forEach((unsubscribe) => unsubscribe());
          };
        };
      }
      exports.mapIntoObserveArray = mapIntoObserveArray;
    }
  });

  // node_modules/@react-facet/core/dist/facet/createFacet.js
  var require_createFacet = __commonJS({
    "node_modules/@react-facet/core/dist/facet/createFacet.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.createFacet = void 0;
      var equalityChecks_1 = require_equalityChecks();
      var types_1 = require_types();
      var scheduler_1 = require_scheduler();
      function createFacet2({ initialValue, startSubscription, equalityCheck = equalityChecks_1.defaultEqualityCheck }) {
        const listeners = /* @__PURE__ */ new Set();
        let currentValue = initialValue;
        let cleanupSubscription;
        const checker = equalityCheck === null || equalityCheck === void 0 ? void 0 : equalityCheck();
        if (initialValue !== types_1.NO_VALUE) {
          if (equalityCheck === equalityChecks_1.defaultEqualityCheck) {
            currentValue = initialValue;
          } else {
            checker(initialValue);
          }
        }
        const update = (newValue) => {
          if (equalityCheck !== void 0) {
            if (equalityCheck === equalityChecks_1.defaultEqualityCheck) {
              const typeofValue = typeof newValue;
              if ((typeofValue === "number" || typeofValue === "string" || typeofValue === "boolean" || newValue === null || newValue === void 0) && currentValue === newValue) {
                return;
              }
            } else {
              if (checker !== void 0 && checker(newValue)) {
                return;
              }
            }
          }
          (0, scheduler_1.batch)(() => {
            currentValue = newValue;
            for (const listener of listeners) {
              listener(currentValue);
            }
          });
        };
        const updateToNoValue = () => {
          currentValue = types_1.NO_VALUE;
        };
        return {
          set: update,
          setWithCallback: (setter) => {
            const value = setter(currentValue);
            if (value === types_1.NO_VALUE) {
              updateToNoValue();
            } else {
              update(value);
            }
          },
          get: () => currentValue,
          observe: (listener) => {
            listeners.add(listener);
            if (currentValue !== types_1.NO_VALUE) {
              listener(currentValue);
            }
            if (listeners.size === 1 && startSubscription) {
              cleanupSubscription = startSubscription(update);
            }
            return () => {
              listeners.delete(listener);
              if (listeners.size === 0 && cleanupSubscription) {
                currentValue = initialValue;
                cleanupSubscription();
              }
            };
          }
        };
      }
      exports.createFacet = createFacet2;
    }
  });

  // node_modules/@react-facet/core/dist/facet/createReadOnlyFacet.js
  var require_createReadOnlyFacet = __commonJS({
    "node_modules/@react-facet/core/dist/facet/createReadOnlyFacet.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.createReadOnlyFacet = void 0;
      var createFacet_1 = require_createFacet();
      function createReadOnlyFacet(options) {
        return (0, createFacet_1.createFacet)(options);
      }
      exports.createReadOnlyFacet = createReadOnlyFacet;
    }
  });

  // node_modules/@react-facet/core/dist/facet/createStaticFacet.js
  var require_createStaticFacet = __commonJS({
    "node_modules/@react-facet/core/dist/facet/createStaticFacet.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.createStaticFacet = void 0;
      var types_1 = require_types();
      function createStaticFacet(value) {
        const facet = {
          get: () => value,
          observe: (listener) => {
            if (value !== types_1.NO_VALUE) {
              listener(value);
            }
            return () => {
            };
          }
        };
        return facet;
      }
      exports.createStaticFacet = createStaticFacet;
    }
  });

  // node_modules/@react-facet/core/dist/facet/index.js
  var require_facet = __commonJS({
    "node_modules/@react-facet/core/dist/facet/index.js"(exports) {
      "use strict";
      var __createBinding = exports && exports.__createBinding || (Object.create ? (function(o, m, k, k2) {
        if (k2 === void 0) k2 = k;
        var desc = Object.getOwnPropertyDescriptor(m, k);
        if (!desc || ("get" in desc ? !m.__esModule : desc.writable || desc.configurable)) {
          desc = { enumerable: true, get: function() {
            return m[k];
          } };
        }
        Object.defineProperty(o, k2, desc);
      }) : (function(o, m, k, k2) {
        if (k2 === void 0) k2 = k;
        o[k2] = m[k];
      }));
      var __exportStar = exports && exports.__exportStar || function(m, exports2) {
        for (var p in m) if (p !== "default" && !Object.prototype.hasOwnProperty.call(exports2, p)) __createBinding(exports2, m, p);
      };
      Object.defineProperty(exports, "__esModule", { value: true });
      __exportStar(require_createFacet(), exports);
      __exportStar(require_createReadOnlyFacet(), exports);
      __exportStar(require_createStaticFacet(), exports);
    }
  });

  // node_modules/@react-facet/core/dist/mapFacets/mapFacetArrayCached.js
  var require_mapFacetArrayCached = __commonJS({
    "node_modules/@react-facet/core/dist/mapFacets/mapFacetArrayCached.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.mapFacetArrayCached = void 0;
      var types_1 = require_types();
      var mapIntoObserveArray_1 = require_mapIntoObserveArray();
      var facet_1 = require_facet();
      function mapFacetArrayCached(facets, fn, equalityCheck) {
        const cachedFacet = (0, facet_1.createFacet)({
          // pass the equalityCheck to the mapIntoObserveArray to prevent triggering the observable in the cachedFacet (bail early)
          startSubscription: (0, mapIntoObserveArray_1.mapIntoObserveArray)(facets, fn, equalityCheck),
          initialValue: types_1.NO_VALUE
        });
        return {
          get: () => {
            const cachedValue = cachedFacet.get();
            if (cachedValue !== types_1.NO_VALUE)
              return cachedValue;
            const dependencyValues = facets.map((facet) => facet.get());
            const hasAllValues = dependencyValues.reduce((acc, value) => acc && value !== types_1.NO_VALUE, true);
            if (!hasAllValues)
              return types_1.NO_VALUE;
            const mappedValue = fn(...dependencyValues);
            if (mappedValue !== types_1.NO_VALUE)
              cachedFacet.set(mappedValue);
            return mappedValue;
          },
          observe: cachedFacet.observe
        };
      }
      exports.mapFacetArrayCached = mapFacetArrayCached;
    }
  });

  // node_modules/@react-facet/core/dist/mapFacets/mapFacetArrayLightweight.js
  var require_mapFacetArrayLightweight = __commonJS({
    "node_modules/@react-facet/core/dist/mapFacets/mapFacetArrayLightweight.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.mapFacetArrayLightweight = void 0;
      var mapIntoObserveArray_1 = require_mapIntoObserveArray();
      var types_1 = require_types();
      function mapFacetArrayLightweight(facets, fn, equalityCheck) {
        return {
          get: () => {
            const dependencyValues = facets.map((facet) => facet.get());
            const hasAllValues = dependencyValues.reduce((acc, value) => acc && value !== types_1.NO_VALUE, true);
            if (!hasAllValues)
              return types_1.NO_VALUE;
            return fn(...dependencyValues);
          },
          observe: (0, mapIntoObserveArray_1.mapIntoObserveArray)(facets, fn, equalityCheck)
        };
      }
      exports.mapFacetArrayLightweight = mapFacetArrayLightweight;
    }
  });

  // node_modules/@react-facet/core/dist/mapFacets/mapIntoObserveSingle.js
  var require_mapIntoObserveSingle = __commonJS({
    "node_modules/@react-facet/core/dist/mapFacets/mapIntoObserveSingle.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.mapIntoObserveSingle = void 0;
      var equalityChecks_1 = require_equalityChecks();
      var types_1 = require_types();
      function mapIntoObserveSingle(facet, fn, equalityCheck) {
        if (equalityCheck === void 0) {
          return (listener) => {
            return facet.observe((value) => {
              const result = fn(value);
              if (result === types_1.NO_VALUE)
                return;
              listener(result);
            });
          };
        }
        if (equalityCheck === equalityChecks_1.defaultEqualityCheck) {
          return (listener) => {
            let currentValue = types_1.NO_VALUE;
            return facet.observe((value) => {
              const result = fn(value);
              if (result === types_1.NO_VALUE)
                return;
              const typeofValue = typeof currentValue;
              if ((typeofValue === "number" || typeofValue === "string" || typeofValue === "boolean" || currentValue === null || currentValue === void 0) && currentValue === result) {
                return;
              }
              currentValue = result;
              listener(result);
            });
          };
        }
        return (listener) => {
          const checker = equalityCheck();
          return facet.observe((value) => {
            const result = fn(value);
            if (result === types_1.NO_VALUE)
              return;
            if (checker(result))
              return;
            listener(result);
          });
        };
      }
      exports.mapIntoObserveSingle = mapIntoObserveSingle;
    }
  });

  // node_modules/@react-facet/core/dist/mapFacets/mapFacetSingleCached.js
  var require_mapFacetSingleCached = __commonJS({
    "node_modules/@react-facet/core/dist/mapFacets/mapFacetSingleCached.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.mapFacetSingleCached = void 0;
      var types_1 = require_types();
      var mapIntoObserveSingle_1 = require_mapIntoObserveSingle();
      var facet_1 = require_facet();
      function mapFacetSingleCached(facet, fn, equalityCheck) {
        const cachedFacet = (0, facet_1.createFacet)({
          // pass the equalityCheck to the mapIntoObserveArray to prevent triggering the observable in the cachedFacet (bail early)
          startSubscription: (0, mapIntoObserveSingle_1.mapIntoObserveSingle)(facet, fn, equalityCheck),
          initialValue: types_1.NO_VALUE
        });
        return {
          get: () => {
            const cachedValue = cachedFacet.get();
            if (cachedValue !== types_1.NO_VALUE)
              return cachedValue;
            const dependencyValue = facet.get();
            if (dependencyValue === types_1.NO_VALUE)
              return types_1.NO_VALUE;
            const mappedValue = fn(dependencyValue);
            if (mappedValue !== types_1.NO_VALUE)
              cachedFacet.set(mappedValue);
            return mappedValue;
          },
          observe: cachedFacet.observe
        };
      }
      exports.mapFacetSingleCached = mapFacetSingleCached;
    }
  });

  // node_modules/@react-facet/core/dist/mapFacets/mapFacetSingleLightweight.js
  var require_mapFacetSingleLightweight = __commonJS({
    "node_modules/@react-facet/core/dist/mapFacets/mapFacetSingleLightweight.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.mapFacetSingleLightweight = void 0;
      var types_1 = require_types();
      var mapIntoObserveSingle_1 = require_mapIntoObserveSingle();
      function mapFacetSingleLightweight(facet, fn, equalityCheck) {
        return {
          get: () => {
            const dependencyValue = facet.get();
            if (dependencyValue === types_1.NO_VALUE)
              return types_1.NO_VALUE;
            return fn(dependencyValue);
          },
          observe: (0, mapIntoObserveSingle_1.mapIntoObserveSingle)(facet, fn, equalityCheck)
        };
      }
      exports.mapFacetSingleLightweight = mapFacetSingleLightweight;
    }
  });

  // node_modules/@react-facet/core/dist/mapFacets/mapFacets.js
  var require_mapFacets = __commonJS({
    "node_modules/@react-facet/core/dist/mapFacets/mapFacets.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.mapFacetsCached = exports.mapFacetsLightweight = void 0;
      var mapFacetArrayCached_1 = require_mapFacetArrayCached();
      var mapFacetArrayLightweight_1 = require_mapFacetArrayLightweight();
      var mapFacetSingleCached_1 = require_mapFacetSingleCached();
      var mapFacetSingleLightweight_1 = require_mapFacetSingleLightweight();
      function mapFacetsLightweight(facets, fn, equalityCheck) {
        if (facets.length === 1) {
          return (0, mapFacetSingleLightweight_1.mapFacetSingleLightweight)(facets[0], fn, equalityCheck);
        } else {
          return (0, mapFacetArrayLightweight_1.mapFacetArrayLightweight)(facets, fn, equalityCheck);
        }
      }
      exports.mapFacetsLightweight = mapFacetsLightweight;
      function mapFacetsCached(facets, fn, equalityCheck) {
        if (facets.length === 1) {
          return (0, mapFacetSingleCached_1.mapFacetSingleCached)(facets[0], fn, equalityCheck);
        } else {
          return (0, mapFacetArrayCached_1.mapFacetArrayCached)(facets, fn, equalityCheck);
        }
      }
      exports.mapFacetsCached = mapFacetsCached;
    }
  });

  // node_modules/@react-facet/core/dist/mapFacets/index.js
  var require_mapFacets2 = __commonJS({
    "node_modules/@react-facet/core/dist/mapFacets/index.js"(exports) {
      "use strict";
      var __createBinding = exports && exports.__createBinding || (Object.create ? (function(o, m, k, k2) {
        if (k2 === void 0) k2 = k;
        var desc = Object.getOwnPropertyDescriptor(m, k);
        if (!desc || ("get" in desc ? !m.__esModule : desc.writable || desc.configurable)) {
          desc = { enumerable: true, get: function() {
            return m[k];
          } };
        }
        Object.defineProperty(o, k2, desc);
      }) : (function(o, m, k, k2) {
        if (k2 === void 0) k2 = k;
        o[k2] = m[k];
      }));
      var __exportStar = exports && exports.__exportStar || function(m, exports2) {
        for (var p in m) if (p !== "default" && !Object.prototype.hasOwnProperty.call(exports2, p)) __createBinding(exports2, m, p);
      };
      Object.defineProperty(exports, "__esModule", { value: true });
      __exportStar(require_mapFacets(), exports);
    }
  });

  // node_modules/@react-facet/core/dist/hooks/useFacetMemo.js
  var require_useFacetMemo = __commonJS({
    "node_modules/@react-facet/core/dist/hooks/useFacetMemo.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.useFacetMemo = void 0;
      var react_1 = require_react();
      var equalityChecks_1 = require_equalityChecks();
      var mapFacets_1 = require_mapFacets2();
      function useFacetMemo(selector, dependencies, facets, equalityCheck = equalityChecks_1.defaultEqualityCheck) {
        const selectorMemoized = (0, react_1.useCallback)(selector, dependencies);
        const facetComposition = (0, react_1.useMemo)(() => {
          return (0, mapFacets_1.mapFacetsCached)(facets, selectorMemoized, equalityCheck);
        }, [selectorMemoized, equalityCheck, ...facets]);
        return facetComposition;
      }
      exports.useFacetMemo = useFacetMemo;
    }
  });

  // node_modules/@react-facet/core/dist/hooks/useFacetUnwrap.js
  var require_useFacetUnwrap = __commonJS({
    "node_modules/@react-facet/core/dist/hooks/useFacetUnwrap.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.useFacetUnwrap = void 0;
      var react_1 = require_react();
      var types_1 = require_types();
      var equalityChecks_1 = require_equalityChecks();
      function useFacetUnwrap(prop, equalityCheck = equalityChecks_1.defaultEqualityCheck) {
        const initializationCleanup = (0, react_1.useMemo)(() => {
          if (!(0, types_1.isFacet)(prop))
            return () => {
            };
          return prop.observe(() => {
          });
        }, [prop]);
        const [state, setState] = (0, react_1.useState)(() => {
          if (!(0, types_1.isFacet)(prop))
            return { value: prop };
          return {
            value: prop.get()
          };
        });
        const previousStateRef = (0, react_1.useRef)(state);
        previousStateRef.current = state;
        (0, react_1.useLayoutEffect)(() => {
          if ((0, types_1.isFacet)(prop)) {
            const isEqual = equalityCheck();
            const startValue = prop.get();
            if (startValue !== types_1.NO_VALUE) {
              isEqual(startValue);
            }
            const cleanup = prop.observe((value) => {
              const { value: previousValue } = previousStateRef.current;
              if (equalityCheck === equalityChecks_1.defaultEqualityCheck) {
                const typeofValue = typeof previousValue;
                if ((typeofValue === "number" || typeofValue === "string" || typeofValue === "boolean" || value === void 0 || value === null) && value === previousValue) {
                  return;
                }
                previousStateRef.current = { value };
                return setState({ value });
              }
              if (previousValue !== types_1.NO_VALUE && isEqual(value)) {
                return;
              }
              return setState({ value });
            });
            initializationCleanup();
            return cleanup;
          }
        }, [prop, equalityCheck, initializationCleanup]);
        return (0, types_1.isFacet)(prop) ? state.value : prop;
      }
      exports.useFacetUnwrap = useFacetUnwrap;
    }
  });

  // node_modules/@react-facet/core/dist/hooks/useFacetMap.js
  var require_useFacetMap = __commonJS({
    "node_modules/@react-facet/core/dist/hooks/useFacetMap.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.useFacetMap = void 0;
      var react_1 = require_react();
      var equalityChecks_1 = require_equalityChecks();
      var mapFacets_1 = require_mapFacets2();
      function useFacetMap2(selector, dependencies, facets, equalityCheck = equalityChecks_1.defaultEqualityCheck) {
        const selectorMemoized = (0, react_1.useCallback)(selector, dependencies);
        const facetComposition = (0, react_1.useMemo)(() => {
          return (0, mapFacets_1.mapFacetsLightweight)(facets, selectorMemoized, equalityCheck);
        }, [selectorMemoized, equalityCheck, ...facets]);
        return facetComposition;
      }
      exports.useFacetMap = useFacetMap2;
    }
  });

  // node_modules/@react-facet/core/dist/components/Map.js
  var require_Map = __commonJS({
    "node_modules/@react-facet/core/dist/components/Map.js"(exports) {
      "use strict";
      var __importDefault = exports && exports.__importDefault || function(mod) {
        return mod && mod.__esModule ? mod : { "default": mod };
      };
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.Map = void 0;
      var react_1 = __importDefault(require_react());
      var useFacetMemo_1 = require_useFacetMemo();
      var useFacetUnwrap_1 = require_useFacetUnwrap();
      var useFacetMap_1 = require_useFacetMap();
      var types_1 = require_types();
      var Map2 = ({ array, children, equalityCheck }) => {
        const lengthValue = (0, useFacetUnwrap_1.useFacetUnwrap)((0, useFacetMap_1.useFacetMap)((array2) => array2.length, [], [array]));
        const lengthNumber = lengthValue !== types_1.NO_VALUE ? lengthValue : 0;
        return react_1.default.createElement(react_1.default.Fragment, null, times((index) => equalityCheck !== void 0 ? react_1.default.createElement(MapChildMemo, { key: index, arrayFacet: array, index, length: lengthNumber, equalityCheck, children }) : react_1.default.createElement(MapChild, { key: index, arrayFacet: array, index, length: lengthNumber, children }), lengthNumber));
      };
      exports.Map = Map2;
      var MapChildMemo = ({ arrayFacet, index, length, children, equalityCheck }) => {
        const childFacet = (0, useFacetMemo_1.useFacetMemo)((array) => {
          if (index < array.length)
            return array[index];
          return types_1.NO_VALUE;
        }, [index], [arrayFacet], equalityCheck);
        return children(childFacet, index, length);
      };
      var MapChild = ({ arrayFacet, index, length, children }) => {
        const childFacet = (0, useFacetMap_1.useFacetMap)((array) => {
          if (index < array.length)
            return array[index];
          return types_1.NO_VALUE;
        }, [index], [arrayFacet]);
        return children(childFacet, index, length);
      };
      var times = (fn, n) => {
        const result = [];
        for (let index = 0; index < n; index++) {
          result.push(fn(index));
        }
        return result;
      };
    }
  });

  // node_modules/@react-facet/core/dist/components/Mount.js
  var require_Mount = __commonJS({
    "node_modules/@react-facet/core/dist/components/Mount.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.Mount = void 0;
      var useFacetUnwrap_1 = require_useFacetUnwrap();
      var Mount = ({ when, children, condition = true }) => {
        const whenValue = (0, useFacetUnwrap_1.useFacetUnwrap)(when);
        return whenValue === condition ? children : null;
      };
      exports.Mount = Mount;
    }
  });

  // node_modules/@react-facet/core/dist/hooks/useFacetCallback.js
  var require_useFacetCallback = __commonJS({
    "node_modules/@react-facet/core/dist/hooks/useFacetCallback.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.useFacetCallback = void 0;
      var react_1 = require_react();
      var types_1 = require_types();
      function useFacetCallback(callback, dependencies, facets, defaultReturnValue) {
        (0, react_1.useEffect)(() => {
          const unsubscribes = facets.map((facet) => facet.observe(() => {
          }));
          return () => {
            unsubscribes.forEach((unsubscribe) => unsubscribe());
          };
        }, facets);
        const callbackMemoized = (0, react_1.useCallback)(callback, dependencies);
        const facetsRef = (0, react_1.useRef)(facets);
        facetsRef.current = facets;
        return (0, react_1.useCallback)((...args) => {
          const facets2 = facetsRef.current;
          const values = facets2.map((facet) => facet.get());
          for (const value of values) {
            if (value === types_1.NO_VALUE)
              return defaultReturnValue !== void 0 ? defaultReturnValue : types_1.NO_VALUE;
          }
          return callbackMemoized(...values)(...args);
        }, [callbackMemoized, defaultReturnValue]);
      }
      exports.useFacetCallback = useFacetCallback;
    }
  });

  // node_modules/@react-facet/core/dist/hooks/useFacetEffect.js
  var require_useFacetEffect = __commonJS({
    "node_modules/@react-facet/core/dist/hooks/useFacetEffect.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.useFacetEffect = exports.createUseFacetEffect = void 0;
      var react_1 = require_react();
      var types_1 = require_types();
      var scheduler_1 = require_scheduler();
      var createUseFacetEffect = (useHook) => {
        return function(effect, dependencies, facets) {
          const effectMemoized = (0, react_1.useCallback)(effect, dependencies);
          useHook(() => {
            let cleanup;
            if (facets.length === 0) {
              return effectMemoized();
            }
            if (facets.length === 1) {
              const unsubscribe = facets[0].observe((value) => {
                if (cleanup !== void 0) {
                  cleanup();
                }
                cleanup = effectMemoized(value);
              });
              return () => {
                unsubscribe();
                if (cleanup !== void 0) {
                  cleanup();
                }
              };
            }
            let hasAllDependencies = false;
            const unsubscribes = [];
            const values = facets.map(() => types_1.NO_VALUE);
            const task = () => {
              hasAllDependencies = hasAllDependencies || values.every((value) => value !== types_1.NO_VALUE);
              if (hasAllDependencies) {
                if (cleanup !== void 0) {
                  cleanup();
                }
                cleanup = effectMemoized(...values);
              }
            };
            facets.forEach((facet, index) => {
              unsubscribes[index] = facet.observe((value) => {
                values[index] = value;
                if (hasAllDependencies) {
                  (0, scheduler_1.scheduleTask)(task);
                } else {
                  task();
                }
              });
            });
            return () => {
              (0, scheduler_1.cancelScheduledTask)(task);
              unsubscribes.forEach((unsubscribe) => unsubscribe());
              if (cleanup !== void 0) {
                cleanup();
              }
            };
          }, [effectMemoized, ...facets]);
        };
      };
      exports.createUseFacetEffect = createUseFacetEffect;
      exports.useFacetEffect = (0, exports.createUseFacetEffect)(react_1.useEffect);
    }
  });

  // node_modules/@react-facet/core/dist/hooks/useFacetLayoutEffect.js
  var require_useFacetLayoutEffect = __commonJS({
    "node_modules/@react-facet/core/dist/hooks/useFacetLayoutEffect.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.useFacetLayoutEffect = void 0;
      var react_1 = require_react();
      var useFacetEffect_1 = require_useFacetEffect();
      exports.useFacetLayoutEffect = (0, useFacetEffect_1.createUseFacetEffect)(react_1.useLayoutEffect);
    }
  });

  // node_modules/@react-facet/core/dist/hooks/useFacetPropSetter.js
  var require_useFacetPropSetter = __commonJS({
    "node_modules/@react-facet/core/dist/hooks/useFacetPropSetter.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.useFacetPropSetter = void 0;
      var react_1 = require_react();
      var types_1 = require_types();
      function useFacetPropSetter(facet, prop) {
        return (0, react_1.useMemo)(() => (value) => {
          facet.setWithCallback((prev) => Object.assign(Object.assign({}, prev !== types_1.NO_VALUE ? prev : {}), { [prop]: value }));
        }, [facet, prop]);
      }
      exports.useFacetPropSetter = useFacetPropSetter;
    }
  });

  // node_modules/@react-facet/core/dist/hooks/useFacetRef.js
  var require_useFacetRef = __commonJS({
    "node_modules/@react-facet/core/dist/hooks/useFacetRef.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.useFacetRef = void 0;
      var react_1 = require_react();
      var useFacetEffect_1 = require_useFacetEffect();
      var types_1 = require_types();
      function useFacetRef(facet, defaultValue) {
        let value = facet.get();
        if (value === types_1.NO_VALUE && defaultValue !== void 0) {
          value = defaultValue;
        }
        const ref = (0, react_1.useRef)(value);
        (0, useFacetEffect_1.useFacetEffect)((value2) => {
          ref.current = value2;
        }, [], [facet]);
        return ref;
      }
      exports.useFacetRef = useFacetRef;
    }
  });

  // node_modules/@react-facet/core/dist/hooks/useFacetState.js
  var require_useFacetState = __commonJS({
    "node_modules/@react-facet/core/dist/hooks/useFacetState.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.useFacetState = void 0;
      var react_1 = require_react();
      var equalityChecks_1 = require_equalityChecks();
      var facet_1 = require_facet();
      var types_1 = require_types();
      var useFacetState = (initialValue, equalityCheck = equalityChecks_1.defaultEqualityCheck) => {
        return (0, react_1.useMemo)(() => {
          const inlineFacet = (0, types_1.isFacet)(initialValue) ? (0, facet_1.createFacet)({
            initialValue: initialValue.get(),
            startSubscription: (update) => {
              const cleanup = initialValue.observe(() => {
              });
              const properInitialValue = initialValue.get();
              if (properInitialValue !== types_1.NO_VALUE) {
                update(properInitialValue);
              }
              cleanup();
              return () => {
              };
            }
          }) : (0, facet_1.createFacet)({ initialValue, equalityCheck });
          const setter = (setter2) => {
            if (isSetterCallback(setter2)) {
              inlineFacet.setWithCallback(setter2);
            } else {
              inlineFacet.set(setter2);
            }
          };
          return [inlineFacet, setter];
        }, []);
      };
      exports.useFacetState = useFacetState;
      var isSetterCallback = (setter) => {
        return typeof setter === "function";
      };
    }
  });

  // node_modules/@react-facet/core/dist/hooks/useFacetReducer.js
  var require_useFacetReducer = __commonJS({
    "node_modules/@react-facet/core/dist/hooks/useFacetReducer.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.useFacetReducer = void 0;
      var react_1 = require_react();
      var equalityChecks_1 = require_equalityChecks();
      var useFacetState_1 = require_useFacetState();
      var useFacetReducer = (reducer, initialState, equalityCheck = equalityChecks_1.defaultEqualityCheck) => {
        const [state, setState] = (0, useFacetState_1.useFacetState)(initialState, equalityCheck);
        const dispatch = (0, react_1.useCallback)((action) => {
          setState((previousState) => reducer(previousState, action));
        }, [reducer, setState]);
        return [state, dispatch];
      };
      exports.useFacetReducer = useFacetReducer;
    }
  });

  // node_modules/@react-facet/core/dist/hooks/useFacetWrap.js
  var require_useFacetWrap = __commonJS({
    "node_modules/@react-facet/core/dist/hooks/useFacetWrap.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.useFacetWrap = void 0;
      var react_1 = require_react();
      var facet_1 = require_facet();
      var types_1 = require_types();
      function useFacetWrap(prop) {
        return (0, react_1.useMemo)(() => (0, types_1.isFacet)(prop) ? prop : (0, facet_1.createStaticFacet)(prop), [prop]);
      }
      exports.useFacetWrap = useFacetWrap;
    }
  });

  // node_modules/@react-facet/core/dist/hooks/useFacetWrapMemo.js
  var require_useFacetWrapMemo = __commonJS({
    "node_modules/@react-facet/core/dist/hooks/useFacetWrapMemo.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.useFacetWrapMemo = void 0;
      var react_1 = require_react();
      var equalityChecks_1 = require_equalityChecks();
      var facet_1 = require_facet();
      var types_1 = require_types();
      function useFacetWrapMemo(prop, equalityCheck = equalityChecks_1.defaultEqualityCheck) {
        const inlineFacet = (0, react_1.useMemo)(
          () => (0, facet_1.createFacet)({ initialValue: (0, types_1.isFacet)(prop) ? prop.get() : prop, equalityCheck }),
          // eslint-disable-next-line react-hooks/exhaustive-deps
          [equalityCheck]
        );
        (0, react_1.useEffect)(() => {
          const is = (0, types_1.isFacet)(prop);
          if (is) {
            return prop.observe(inlineFacet.set);
          }
          inlineFacet.set(prop);
        }, [prop, inlineFacet]);
        return inlineFacet;
      }
      exports.useFacetWrapMemo = useFacetWrapMemo;
    }
  });

  // node_modules/@react-facet/core/dist/hooks/useFacetTransition.js
  var require_useFacetTransition = __commonJS({
    "node_modules/@react-facet/core/dist/hooks/useFacetTransition.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.useFacetTransition = void 0;
      var react_1 = require_react();
      var scheduler_1 = require_scheduler();
      var useFacetTransition = () => {
        const [isPending, reactStartTransition] = (0, react_1.useTransition)();
        const startTransition = (0, react_1.useCallback)((fn) => {
          reactStartTransition(() => (0, scheduler_1.batchTransition)(fn));
        }, []);
        return [isPending, startTransition];
      };
      exports.useFacetTransition = useFacetTransition;
    }
  });

  // node_modules/@react-facet/core/dist/hooks/index.js
  var require_hooks = __commonJS({
    "node_modules/@react-facet/core/dist/hooks/index.js"(exports) {
      "use strict";
      var __createBinding = exports && exports.__createBinding || (Object.create ? (function(o, m, k, k2) {
        if (k2 === void 0) k2 = k;
        var desc = Object.getOwnPropertyDescriptor(m, k);
        if (!desc || ("get" in desc ? !m.__esModule : desc.writable || desc.configurable)) {
          desc = { enumerable: true, get: function() {
            return m[k];
          } };
        }
        Object.defineProperty(o, k2, desc);
      }) : (function(o, m, k, k2) {
        if (k2 === void 0) k2 = k;
        o[k2] = m[k];
      }));
      var __exportStar = exports && exports.__exportStar || function(m, exports2) {
        for (var p in m) if (p !== "default" && !Object.prototype.hasOwnProperty.call(exports2, p)) __createBinding(exports2, m, p);
      };
      Object.defineProperty(exports, "__esModule", { value: true });
      __exportStar(require_useFacetCallback(), exports);
      __exportStar(require_useFacetEffect(), exports);
      __exportStar(require_useFacetLayoutEffect(), exports);
      __exportStar(require_useFacetMap(), exports);
      __exportStar(require_useFacetMemo(), exports);
      __exportStar(require_useFacetPropSetter(), exports);
      __exportStar(require_useFacetRef(), exports);
      __exportStar(require_useFacetReducer(), exports);
      __exportStar(require_useFacetState(), exports);
      __exportStar(require_useFacetUnwrap(), exports);
      __exportStar(require_useFacetWrap(), exports);
      __exportStar(require_useFacetWrapMemo(), exports);
      __exportStar(require_useFacetTransition(), exports);
    }
  });

  // node_modules/@react-facet/core/dist/components/Unwrap.js
  var require_Unwrap = __commonJS({
    "node_modules/@react-facet/core/dist/components/Unwrap.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.Unwrap = void 0;
      var hooks_1 = require_hooks();
      var types_1 = require_types();
      var Unwrap = ({ data, children }) => {
        const unwrapped = (0, hooks_1.useFacetUnwrap)(data);
        return unwrapped === types_1.NO_VALUE ? null : children(unwrapped);
      };
      exports.Unwrap = Unwrap;
    }
  });

  // node_modules/@react-facet/core/dist/components/Times.js
  var require_Times = __commonJS({
    "node_modules/@react-facet/core/dist/components/Times.js"(exports) {
      "use strict";
      var __importDefault = exports && exports.__importDefault || function(mod) {
        return mod && mod.__esModule ? mod : { "default": mod };
      };
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.Times = void 0;
      var react_1 = __importDefault(require_react());
      var Unwrap_1 = require_Unwrap();
      var Times = ({ count, children }) => {
        return react_1.default.createElement(Unwrap_1.Unwrap, { data: count }, (count2) => {
          const array = new Array(count2);
          for (let index = 0; index < count2; index++) {
            array[index] = react_1.default.createElement(react_1.default.Fragment, { key: index }, children(index, count2));
          }
          return react_1.default.createElement(react_1.default.Fragment, null, array);
        });
      };
      exports.Times = Times;
    }
  });

  // node_modules/@react-facet/core/dist/components/With.js
  var require_With = __commonJS({
    "node_modules/@react-facet/core/dist/components/With.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.With = void 0;
      var useFacetMemo_1 = require_useFacetMemo();
      var useFacetUnwrap_1 = require_useFacetUnwrap();
      var useFacetMap_1 = require_useFacetMap();
      var types_1 = require_types();
      var With = ({ data, children }) => {
        const shouldRenderFacet = (0, useFacetMap_1.useFacetMap)((data2) => data2 !== null && data2 !== void 0, [], [data]);
        const shouldRender = (0, useFacetUnwrap_1.useFacetUnwrap)(shouldRenderFacet);
        const nonNullData = (0, useFacetMemo_1.useFacetMemo)((data2) => data2 !== null && data2 !== void 0 ? data2 : types_1.NO_VALUE, [], [data]);
        return shouldRender === true ? children(nonNullData) : null;
      };
      exports.With = With;
    }
  });

  // node_modules/@react-facet/core/dist/components/index.js
  var require_components = __commonJS({
    "node_modules/@react-facet/core/dist/components/index.js"(exports) {
      "use strict";
      var __createBinding = exports && exports.__createBinding || (Object.create ? (function(o, m, k, k2) {
        if (k2 === void 0) k2 = k;
        var desc = Object.getOwnPropertyDescriptor(m, k);
        if (!desc || ("get" in desc ? !m.__esModule : desc.writable || desc.configurable)) {
          desc = { enumerable: true, get: function() {
            return m[k];
          } };
        }
        Object.defineProperty(o, k2, desc);
      }) : (function(o, m, k, k2) {
        if (k2 === void 0) k2 = k;
        o[k2] = m[k];
      }));
      var __exportStar = exports && exports.__exportStar || function(m, exports2) {
        for (var p in m) if (p !== "default" && !Object.prototype.hasOwnProperty.call(exports2, p)) __createBinding(exports2, m, p);
      };
      Object.defineProperty(exports, "__esModule", { value: true });
      __exportStar(require_Map(), exports);
      __exportStar(require_Mount(), exports);
      __exportStar(require_Times(), exports);
      __exportStar(require_Unwrap(), exports);
      __exportStar(require_With(), exports);
    }
  });

  // node_modules/@react-facet/core/dist/createFacetContext.js
  var require_createFacetContext = __commonJS({
    "node_modules/@react-facet/core/dist/createFacetContext.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.createFacetContext = void 0;
      var react_1 = require_react();
      function createFacetContext(initialValue) {
        let warnedAboutInvalidAccess = false;
        const facet = {
          get: () => initialValue,
          observe: (listener) => {
            if (false) {
              console.log(`Accessing a static facet created through createFacetContext, perhaps you're missing a Context Provider? initialValue: `, parseInitialValue(initialValue));
              warnedAboutInvalidAccess = true;
            }
            listener(initialValue);
            return () => {
            };
          }
        };
        const context = (0, react_1.createContext)(facet);
        return context;
      }
      exports.createFacetContext = createFacetContext;
    }
  });

  // node_modules/@react-facet/core/dist/helpers/hasDefinedValue.js
  var require_hasDefinedValue = __commonJS({
    "node_modules/@react-facet/core/dist/helpers/hasDefinedValue.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.hasDefinedValue = void 0;
      var types_1 = require_types();
      var hasDefinedValue = (value) => value !== void 0 && value !== null && value !== types_1.NO_VALUE;
      exports.hasDefinedValue = hasDefinedValue;
    }
  });

  // node_modules/@react-facet/core/dist/helpers/areAllDefinedValues.js
  var require_areAllDefinedValues = __commonJS({
    "node_modules/@react-facet/core/dist/helpers/areAllDefinedValues.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.areAllDefinedValues = void 0;
      var hasDefinedValue_1 = require_hasDefinedValue();
      var areAllDefinedValues = (facetValues) => {
        for (let i = 0; i < facetValues.length; i++) {
          if (!(0, hasDefinedValue_1.hasDefinedValue)(facetValues[i])) {
            return false;
          }
        }
        return true;
      };
      exports.areAllDefinedValues = areAllDefinedValues;
    }
  });

  // node_modules/@react-facet/core/dist/helpers/multiObserve.js
  var require_multiObserve = __commonJS({
    "node_modules/@react-facet/core/dist/helpers/multiObserve.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.multiObserve = void 0;
      var types_1 = require_types();
      function multiObserve(effect, facets) {
        if (facets.length === 1) {
          return facets[0].observe(effect);
        }
        let cleanup;
        let hasAllDependencies = false;
        const unsubscribes = [];
        const values = facets.map(() => types_1.NO_VALUE);
        for (let i = 0; i < facets.length; i++) {
          unsubscribes[i] = facets[i].observe((value) => {
            values[i] = value;
            hasAllDependencies = hasAllDependencies || values.every((value2) => value2 !== types_1.NO_VALUE);
            if (hasAllDependencies) {
              if (cleanup !== void 0) {
                cleanup();
              }
              cleanup = effect(...values);
            }
          });
        }
        return () => {
          for (let index = 0; index < unsubscribes.length; index++) {
            unsubscribes[index]();
          }
          if (cleanup !== void 0) {
            cleanup();
          }
        };
      }
      exports.multiObserve = multiObserve;
    }
  });

  // node_modules/@react-facet/core/dist/helpers/asPromise.js
  var require_asPromise = __commonJS({
    "node_modules/@react-facet/core/dist/helpers/asPromise.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.asPromise = void 0;
      var types_1 = require_types();
      var asPromise = (facet) => {
        let resolve = noop;
        const promise = new Promise((_resolve) => {
          resolve = _resolve;
        });
        const value = facet.get();
        if (value !== types_1.NO_VALUE) {
          resolve(value);
          return {
            promise,
            cancel: noop
          };
        }
        const cleanup = facet.observe(resolve);
        return {
          promise: promise.then((value2) => {
            cleanup();
            return value2;
          }),
          cancel: cleanup
        };
      };
      exports.asPromise = asPromise;
      var noop = () => {
      };
    }
  });

  // node_modules/@react-facet/core/dist/helpers/index.js
  var require_helpers = __commonJS({
    "node_modules/@react-facet/core/dist/helpers/index.js"(exports) {
      "use strict";
      var __createBinding = exports && exports.__createBinding || (Object.create ? (function(o, m, k, k2) {
        if (k2 === void 0) k2 = k;
        var desc = Object.getOwnPropertyDescriptor(m, k);
        if (!desc || ("get" in desc ? !m.__esModule : desc.writable || desc.configurable)) {
          desc = { enumerable: true, get: function() {
            return m[k];
          } };
        }
        Object.defineProperty(o, k2, desc);
      }) : (function(o, m, k, k2) {
        if (k2 === void 0) k2 = k;
        o[k2] = m[k];
      }));
      var __exportStar = exports && exports.__exportStar || function(m, exports2) {
        for (var p in m) if (p !== "default" && !Object.prototype.hasOwnProperty.call(exports2, p)) __createBinding(exports2, m, p);
      };
      Object.defineProperty(exports, "__esModule", { value: true });
      __exportStar(require_areAllDefinedValues(), exports);
      __exportStar(require_hasDefinedValue(), exports);
      __exportStar(require_multiObserve(), exports);
      __exportStar(require_asPromise(), exports);
    }
  });

  // node_modules/@react-facet/core/dist/startFacetTransition.js
  var require_startFacetTransition = __commonJS({
    "node_modules/@react-facet/core/dist/startFacetTransition.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.startFacetTransition = void 0;
      var react_1 = require_react();
      var scheduler_1 = require_scheduler();
      var startFacetTransition = (fn) => {
        (0, react_1.startTransition)(() => (0, scheduler_1.batchTransition)(fn));
      };
      exports.startFacetTransition = startFacetTransition;
    }
  });

  // node_modules/@react-facet/core/dist/index.js
  var require_dist = __commonJS({
    "node_modules/@react-facet/core/dist/index.js"(exports) {
      "use strict";
      var __createBinding = exports && exports.__createBinding || (Object.create ? (function(o, m, k, k2) {
        if (k2 === void 0) k2 = k;
        var desc = Object.getOwnPropertyDescriptor(m, k);
        if (!desc || ("get" in desc ? !m.__esModule : desc.writable || desc.configurable)) {
          desc = { enumerable: true, get: function() {
            return m[k];
          } };
        }
        Object.defineProperty(o, k2, desc);
      }) : (function(o, m, k, k2) {
        if (k2 === void 0) k2 = k;
        o[k2] = m[k];
      }));
      var __exportStar = exports && exports.__exportStar || function(m, exports2) {
        for (var p in m) if (p !== "default" && !Object.prototype.hasOwnProperty.call(exports2, p)) __createBinding(exports2, m, p);
      };
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.batch = void 0;
      __exportStar(require_components(), exports);
      __exportStar(require_createEqualityChecks(), exports);
      __exportStar(require_createFacetContext(), exports);
      __exportStar(require_equalityChecks(), exports);
      __exportStar(require_facet(), exports);
      __exportStar(require_helpers(), exports);
      __exportStar(require_hooks(), exports);
      __exportStar(require_mapFacets2(), exports);
      __exportStar(require_types(), exports);
      __exportStar(require_startFacetTransition(), exports);
      var scheduler_1 = require_scheduler();
      Object.defineProperty(exports, "batch", { enumerable: true, get: function() {
        return scheduler_1.batch;
      } });
    }
  });

  // node_modules/scheduler/cjs/scheduler.production.min.js
  var require_scheduler_production_min = __commonJS({
    "node_modules/scheduler/cjs/scheduler.production.min.js"(exports) {
      "use strict";
      function f(a, b) {
        var c = a.length;
        a.push(b);
        a: for (; 0 < c; ) {
          var d = c - 1 >>> 1, e = a[d];
          if (0 < g(e, b)) a[d] = b, a[c] = e, c = d;
          else break a;
        }
      }
      function h(a) {
        return 0 === a.length ? null : a[0];
      }
      function k(a) {
        if (0 === a.length) return null;
        var b = a[0], c = a.pop();
        if (c !== b) {
          a[0] = c;
          a: for (var d = 0, e = a.length, w = e >>> 1; d < w; ) {
            var m = 2 * (d + 1) - 1, C = a[m], n = m + 1, x = a[n];
            if (0 > g(C, c)) n < e && 0 > g(x, C) ? (a[d] = x, a[n] = c, d = n) : (a[d] = C, a[m] = c, d = m);
            else if (n < e && 0 > g(x, c)) a[d] = x, a[n] = c, d = n;
            else break a;
          }
        }
        return b;
      }
      function g(a, b) {
        var c = a.sortIndex - b.sortIndex;
        return 0 !== c ? c : a.id - b.id;
      }
      if ("object" === typeof performance && "function" === typeof performance.now) {
        l = performance;
        exports.unstable_now = function() {
          return l.now();
        };
      } else {
        p = Date, q = p.now();
        exports.unstable_now = function() {
          return p.now() - q;
        };
      }
      var l;
      var p;
      var q;
      var r = [];
      var t = [];
      var u = 1;
      var v = null;
      var y = 3;
      var z = false;
      var A = false;
      var B = false;
      var D = "function" === typeof setTimeout ? setTimeout : null;
      var E = "function" === typeof clearTimeout ? clearTimeout : null;
      var F = "undefined" !== typeof setImmediate ? setImmediate : null;
      "undefined" !== typeof navigator && void 0 !== navigator.scheduling && void 0 !== navigator.scheduling.isInputPending && navigator.scheduling.isInputPending.bind(navigator.scheduling);
      function G(a) {
        for (var b = h(t); null !== b; ) {
          if (null === b.callback) k(t);
          else if (b.startTime <= a) k(t), b.sortIndex = b.expirationTime, f(r, b);
          else break;
          b = h(t);
        }
      }
      function H(a) {
        B = false;
        G(a);
        if (!A) if (null !== h(r)) A = true, I(J);
        else {
          var b = h(t);
          null !== b && K(H, b.startTime - a);
        }
      }
      function J(a, b) {
        A = false;
        B && (B = false, E(L), L = -1);
        z = true;
        var c = y;
        try {
          G(b);
          for (v = h(r); null !== v && (!(v.expirationTime > b) || a && !M()); ) {
            var d = v.callback;
            if ("function" === typeof d) {
              v.callback = null;
              y = v.priorityLevel;
              var e = d(v.expirationTime <= b);
              b = exports.unstable_now();
              "function" === typeof e ? v.callback = e : v === h(r) && k(r);
              G(b);
            } else k(r);
            v = h(r);
          }
          if (null !== v) var w = true;
          else {
            var m = h(t);
            null !== m && K(H, m.startTime - b);
            w = false;
          }
          return w;
        } finally {
          v = null, y = c, z = false;
        }
      }
      var N = false;
      var O = null;
      var L = -1;
      var P = 5;
      var Q = -1;
      function M() {
        return exports.unstable_now() - Q < P ? false : true;
      }
      function R() {
        if (null !== O) {
          var a = exports.unstable_now();
          Q = a;
          var b = true;
          try {
            b = O(true, a);
          } finally {
            b ? S() : (N = false, O = null);
          }
        } else N = false;
      }
      var S;
      if ("function" === typeof F) S = function() {
        F(R);
      };
      else if ("undefined" !== typeof MessageChannel) {
        T = new MessageChannel(), U = T.port2;
        T.port1.onmessage = R;
        S = function() {
          U.postMessage(null);
        };
      } else S = function() {
        D(R, 0);
      };
      var T;
      var U;
      function I(a) {
        O = a;
        N || (N = true, S());
      }
      function K(a, b) {
        L = D(function() {
          a(exports.unstable_now());
        }, b);
      }
      exports.unstable_IdlePriority = 5;
      exports.unstable_ImmediatePriority = 1;
      exports.unstable_LowPriority = 4;
      exports.unstable_NormalPriority = 3;
      exports.unstable_Profiling = null;
      exports.unstable_UserBlockingPriority = 2;
      exports.unstable_cancelCallback = function(a) {
        a.callback = null;
      };
      exports.unstable_continueExecution = function() {
        A || z || (A = true, I(J));
      };
      exports.unstable_forceFrameRate = function(a) {
        0 > a || 125 < a ? console.error("forceFrameRate takes a positive int between 0 and 125, forcing frame rates higher than 125 fps is not supported") : P = 0 < a ? Math.floor(1e3 / a) : 5;
      };
      exports.unstable_getCurrentPriorityLevel = function() {
        return y;
      };
      exports.unstable_getFirstCallbackNode = function() {
        return h(r);
      };
      exports.unstable_next = function(a) {
        switch (y) {
          case 1:
          case 2:
          case 3:
            var b = 3;
            break;
          default:
            b = y;
        }
        var c = y;
        y = b;
        try {
          return a();
        } finally {
          y = c;
        }
      };
      exports.unstable_pauseExecution = function() {
      };
      exports.unstable_requestPaint = function() {
      };
      exports.unstable_runWithPriority = function(a, b) {
        switch (a) {
          case 1:
          case 2:
          case 3:
          case 4:
          case 5:
            break;
          default:
            a = 3;
        }
        var c = y;
        y = a;
        try {
          return b();
        } finally {
          y = c;
        }
      };
      exports.unstable_scheduleCallback = function(a, b, c) {
        var d = exports.unstable_now();
        "object" === typeof c && null !== c ? (c = c.delay, c = "number" === typeof c && 0 < c ? d + c : d) : c = d;
        switch (a) {
          case 1:
            var e = -1;
            break;
          case 2:
            e = 250;
            break;
          case 5:
            e = 1073741823;
            break;
          case 4:
            e = 1e4;
            break;
          default:
            e = 5e3;
        }
        e = c + e;
        a = { id: u++, callback: b, priorityLevel: a, startTime: c, expirationTime: e, sortIndex: -1 };
        c > d ? (a.sortIndex = c, f(t, a), null === h(r) && a === h(t) && (B ? (E(L), L = -1) : B = true, K(H, c - d))) : (a.sortIndex = e, f(r, a), A || z || (A = true, I(J)));
        return a;
      };
      exports.unstable_shouldYield = M;
      exports.unstable_wrapCallback = function(a) {
        var b = y;
        return function() {
          var c = y;
          y = b;
          try {
            return a.apply(this, arguments);
          } finally {
            y = c;
          }
        };
      };
    }
  });

  // node_modules/scheduler/index.js
  var require_scheduler2 = __commonJS({
    "node_modules/scheduler/index.js"(exports, module) {
      "use strict";
      if (true) {
        module.exports = require_scheduler_production_min();
      } else {
        module.exports = null;
      }
    }
  });

  // node_modules/react-reconciler/cjs/react-reconciler.production.min.js
  var require_react_reconciler_production_min = __commonJS({
    "node_modules/react-reconciler/cjs/react-reconciler.production.min.js"(exports, module) {
      module.exports = function $$$reconciler($$$hostConfig) {
        var exports2 = {};
        "use strict";
        var aa = require_react(), ba = require_scheduler2(), ca = Object.assign;
        function n(a) {
          for (var b = "https://reactjs.org/docs/error-decoder.html?invariant=" + a, c = 1; c < arguments.length; c++) b += "&args[]=" + encodeURIComponent(arguments[c]);
          return "Minified React error #" + a + "; visit " + b + " for the full message or use the non-minified dev environment for full errors and additional helpful warnings.";
        }
        var da = aa.__SECRET_INTERNALS_DO_NOT_USE_OR_YOU_WILL_BE_FIRED, ea = /* @__PURE__ */ Symbol.for("react.element"), fa = /* @__PURE__ */ Symbol.for("react.portal"), ha = /* @__PURE__ */ Symbol.for("react.fragment"), ia = /* @__PURE__ */ Symbol.for("react.strict_mode"), ja = /* @__PURE__ */ Symbol.for("react.profiler"), ka = /* @__PURE__ */ Symbol.for("react.provider"), la = /* @__PURE__ */ Symbol.for("react.context"), ma = /* @__PURE__ */ Symbol.for("react.forward_ref"), na = /* @__PURE__ */ Symbol.for("react.suspense"), oa = /* @__PURE__ */ Symbol.for("react.suspense_list"), pa = /* @__PURE__ */ Symbol.for("react.memo"), qa = /* @__PURE__ */ Symbol.for("react.lazy");
        /* @__PURE__ */ Symbol.for("react.scope");
        /* @__PURE__ */ Symbol.for("react.debug_trace_mode");
        var ra = /* @__PURE__ */ Symbol.for("react.offscreen");
        /* @__PURE__ */ Symbol.for("react.legacy_hidden");
        /* @__PURE__ */ Symbol.for("react.cache");
        /* @__PURE__ */ Symbol.for("react.tracing_marker");
        var sa = Symbol.iterator;
        function ta(a) {
          if (null === a || "object" !== typeof a) return null;
          a = sa && a[sa] || a["@@iterator"];
          return "function" === typeof a ? a : null;
        }
        function ua(a) {
          if (null == a) return null;
          if ("function" === typeof a) return a.displayName || a.name || null;
          if ("string" === typeof a) return a;
          switch (a) {
            case ha:
              return "Fragment";
            case fa:
              return "Portal";
            case ja:
              return "Profiler";
            case ia:
              return "StrictMode";
            case na:
              return "Suspense";
            case oa:
              return "SuspenseList";
          }
          if ("object" === typeof a) switch (a.$$typeof) {
            case la:
              return (a.displayName || "Context") + ".Consumer";
            case ka:
              return (a._context.displayName || "Context") + ".Provider";
            case ma:
              var b = a.render;
              a = a.displayName;
              a || (a = b.displayName || b.name || "", a = "" !== a ? "ForwardRef(" + a + ")" : "ForwardRef");
              return a;
            case pa:
              return b = a.displayName || null, null !== b ? b : ua(a.type) || "Memo";
            case qa:
              b = a._payload;
              a = a._init;
              try {
                return ua(a(b));
              } catch (c) {
              }
          }
          return null;
        }
        function va(a) {
          var b = a.type;
          switch (a.tag) {
            case 24:
              return "Cache";
            case 9:
              return (b.displayName || "Context") + ".Consumer";
            case 10:
              return (b._context.displayName || "Context") + ".Provider";
            case 18:
              return "DehydratedFragment";
            case 11:
              return a = b.render, a = a.displayName || a.name || "", b.displayName || ("" !== a ? "ForwardRef(" + a + ")" : "ForwardRef");
            case 7:
              return "Fragment";
            case 5:
              return b;
            case 4:
              return "Portal";
            case 3:
              return "Root";
            case 6:
              return "Text";
            case 16:
              return ua(b);
            case 8:
              return b === ia ? "StrictMode" : "Mode";
            case 22:
              return "Offscreen";
            case 12:
              return "Profiler";
            case 21:
              return "Scope";
            case 13:
              return "Suspense";
            case 19:
              return "SuspenseList";
            case 25:
              return "TracingMarker";
            case 1:
            case 0:
            case 17:
            case 2:
            case 14:
            case 15:
              if ("function" === typeof b) return b.displayName || b.name || null;
              if ("string" === typeof b) return b;
          }
          return null;
        }
        function wa(a) {
          var b = a, c = a;
          if (a.alternate) for (; b.return; ) b = b.return;
          else {
            a = b;
            do
              b = a, 0 !== (b.flags & 4098) && (c = b.return), a = b.return;
            while (a);
          }
          return 3 === b.tag ? c : null;
        }
        function xa(a) {
          if (wa(a) !== a) throw Error(n(188));
        }
        function ya(a) {
          var b = a.alternate;
          if (!b) {
            b = wa(a);
            if (null === b) throw Error(n(188));
            return b !== a ? null : a;
          }
          for (var c = a, d = b; ; ) {
            var e = c.return;
            if (null === e) break;
            var f = e.alternate;
            if (null === f) {
              d = e.return;
              if (null !== d) {
                c = d;
                continue;
              }
              break;
            }
            if (e.child === f.child) {
              for (f = e.child; f; ) {
                if (f === c) return xa(e), a;
                if (f === d) return xa(e), b;
                f = f.sibling;
              }
              throw Error(n(188));
            }
            if (c.return !== d.return) c = e, d = f;
            else {
              for (var g = false, h = e.child; h; ) {
                if (h === c) {
                  g = true;
                  c = e;
                  d = f;
                  break;
                }
                if (h === d) {
                  g = true;
                  d = e;
                  c = f;
                  break;
                }
                h = h.sibling;
              }
              if (!g) {
                for (h = f.child; h; ) {
                  if (h === c) {
                    g = true;
                    c = f;
                    d = e;
                    break;
                  }
                  if (h === d) {
                    g = true;
                    d = f;
                    c = e;
                    break;
                  }
                  h = h.sibling;
                }
                if (!g) throw Error(n(189));
              }
            }
            if (c.alternate !== d) throw Error(n(190));
          }
          if (3 !== c.tag) throw Error(n(188));
          return c.stateNode.current === c ? a : b;
        }
        function Aa(a) {
          a = ya(a);
          return null !== a ? Ba(a) : null;
        }
        function Ba(a) {
          if (5 === a.tag || 6 === a.tag) return a;
          for (a = a.child; null !== a; ) {
            var b = Ba(a);
            if (null !== b) return b;
            a = a.sibling;
          }
          return null;
        }
        function Ca(a) {
          if (5 === a.tag || 6 === a.tag) return a;
          for (a = a.child; null !== a; ) {
            if (4 !== a.tag) {
              var b = Ca(a);
              if (null !== b) return b;
            }
            a = a.sibling;
          }
          return null;
        }
        var Da = Array.isArray, Ea = $$$hostConfig.getPublicInstance, Fa = $$$hostConfig.getRootHostContext, Ga = $$$hostConfig.getChildHostContext, Ha = $$$hostConfig.prepareForCommit, Ia = $$$hostConfig.resetAfterCommit, Ja = $$$hostConfig.createInstance, Ka = $$$hostConfig.appendInitialChild, La = $$$hostConfig.finalizeInitialChildren, Ma = $$$hostConfig.prepareUpdate, Na = $$$hostConfig.shouldSetTextContent, Oa = $$$hostConfig.createTextInstance, Pa = $$$hostConfig.scheduleTimeout, Qa = $$$hostConfig.cancelTimeout, Ra = $$$hostConfig.noTimeout, Sa = $$$hostConfig.isPrimaryRenderer, Ta = $$$hostConfig.supportsMutation, Ua = $$$hostConfig.supportsPersistence, Va = $$$hostConfig.supportsHydration, Wa = $$$hostConfig.getInstanceFromNode, Xa = $$$hostConfig.preparePortalMount, Ya = $$$hostConfig.getCurrentEventPriority, Za = $$$hostConfig.detachDeletedInstance, $a = $$$hostConfig.supportsMicrotasks, ab = $$$hostConfig.scheduleMicrotask, bb = $$$hostConfig.supportsTestSelectors, cb = $$$hostConfig.findFiberRoot, db = $$$hostConfig.getBoundingRect, eb = $$$hostConfig.getTextContent, fb = $$$hostConfig.isHiddenSubtree, gb = $$$hostConfig.matchAccessibilityRole, hb = $$$hostConfig.setFocusIfFocusable, ib = $$$hostConfig.setupIntersectionObserver, jb = $$$hostConfig.appendChild, kb = $$$hostConfig.appendChildToContainer, lb = $$$hostConfig.commitTextUpdate, mb = $$$hostConfig.commitMount, nb = $$$hostConfig.commitUpdate, ob = $$$hostConfig.insertBefore, pb = $$$hostConfig.insertInContainerBefore, qb = $$$hostConfig.removeChild, rb = $$$hostConfig.removeChildFromContainer, sb = $$$hostConfig.resetTextContent, tb = $$$hostConfig.hideInstance, ub = $$$hostConfig.hideTextInstance, vb = $$$hostConfig.unhideInstance, wb = $$$hostConfig.unhideTextInstance, xb = $$$hostConfig.clearContainer, yb = $$$hostConfig.cloneInstance, zb = $$$hostConfig.createContainerChildSet, Ab = $$$hostConfig.appendChildToContainerChildSet, Bb = $$$hostConfig.finalizeContainerChildren, Cb = $$$hostConfig.replaceContainerChildren, Eb = $$$hostConfig.cloneHiddenInstance, Fb = $$$hostConfig.cloneHiddenTextInstance, Gb = $$$hostConfig.canHydrateInstance, Hb = $$$hostConfig.canHydrateTextInstance, Ib = $$$hostConfig.canHydrateSuspenseInstance, Jb = $$$hostConfig.isSuspenseInstancePending, Kb = $$$hostConfig.isSuspenseInstanceFallback, Lb = $$$hostConfig.registerSuspenseInstanceRetry, Mb = $$$hostConfig.getNextHydratableSibling, Nb = $$$hostConfig.getFirstHydratableChild, Ob = $$$hostConfig.getFirstHydratableChildWithinContainer, Pb = $$$hostConfig.getFirstHydratableChildWithinSuspenseInstance, Qb = $$$hostConfig.hydrateInstance, Rb = $$$hostConfig.hydrateTextInstance, Sb = $$$hostConfig.hydrateSuspenseInstance, Tb = $$$hostConfig.getNextHydratableInstanceAfterSuspenseInstance, Ub = $$$hostConfig.commitHydratedContainer, Vb = $$$hostConfig.commitHydratedSuspenseInstance, Wb = $$$hostConfig.clearSuspenseBoundary, Xb = $$$hostConfig.clearSuspenseBoundaryFromContainer, Yb = $$$hostConfig.shouldDeleteUnhydratedTailInstances, Zb = $$$hostConfig.didNotMatchHydratedContainerTextInstance, $b = $$$hostConfig.didNotMatchHydratedTextInstance, ac;
        function bc(a) {
          if (void 0 === ac) try {
            throw Error();
          } catch (c) {
            var b = c.stack.trim().match(/\n( *(at )?)/);
            ac = b && b[1] || "";
          }
          return "\n" + ac + a;
        }
        var cc = false;
        function dc(a, b) {
          if (!a || cc) return "";
          cc = true;
          var c = Error.prepareStackTrace;
          Error.prepareStackTrace = void 0;
          try {
            if (b) if (b = function() {
              throw Error();
            }, Object.defineProperty(b.prototype, "props", { set: function() {
              throw Error();
            } }), "object" === typeof Reflect && Reflect.construct) {
              try {
                Reflect.construct(b, []);
              } catch (l) {
                var d = l;
              }
              Reflect.construct(a, [], b);
            } else {
              try {
                b.call();
              } catch (l) {
                d = l;
              }
              a.call(b.prototype);
            }
            else {
              try {
                throw Error();
              } catch (l) {
                d = l;
              }
              a();
            }
          } catch (l) {
            if (l && d && "string" === typeof l.stack) {
              for (var e = l.stack.split("\n"), f = d.stack.split("\n"), g = e.length - 1, h = f.length - 1; 1 <= g && 0 <= h && e[g] !== f[h]; ) h--;
              for (; 1 <= g && 0 <= h; g--, h--) if (e[g] !== f[h]) {
                if (1 !== g || 1 !== h) {
                  do
                    if (g--, h--, 0 > h || e[g] !== f[h]) {
                      var k = "\n" + e[g].replace(" at new ", " at ");
                      a.displayName && k.includes("<anonymous>") && (k = k.replace("<anonymous>", a.displayName));
                      return k;
                    }
                  while (1 <= g && 0 <= h);
                }
                break;
              }
            }
          } finally {
            cc = false, Error.prepareStackTrace = c;
          }
          return (a = a ? a.displayName || a.name : "") ? bc(a) : "";
        }
        var ec = Object.prototype.hasOwnProperty, fc = [], gc = -1;
        function hc(a) {
          return { current: a };
        }
        function p(a) {
          0 > gc || (a.current = fc[gc], fc[gc] = null, gc--);
        }
        function v(a, b) {
          gc++;
          fc[gc] = a.current;
          a.current = b;
        }
        var ic = {}, x = hc(ic), z = hc(false), jc = ic;
        function kc(a, b) {
          var c = a.type.contextTypes;
          if (!c) return ic;
          var d = a.stateNode;
          if (d && d.__reactInternalMemoizedUnmaskedChildContext === b) return d.__reactInternalMemoizedMaskedChildContext;
          var e = {}, f;
          for (f in c) e[f] = b[f];
          d && (a = a.stateNode, a.__reactInternalMemoizedUnmaskedChildContext = b, a.__reactInternalMemoizedMaskedChildContext = e);
          return e;
        }
        function A(a) {
          a = a.childContextTypes;
          return null !== a && void 0 !== a;
        }
        function lc() {
          p(z);
          p(x);
        }
        function mc(a, b, c) {
          if (x.current !== ic) throw Error(n(168));
          v(x, b);
          v(z, c);
        }
        function nc(a, b, c) {
          var d = a.stateNode;
          b = b.childContextTypes;
          if ("function" !== typeof d.getChildContext) return c;
          d = d.getChildContext();
          for (var e in d) if (!(e in b)) throw Error(n(108, va(a) || "Unknown", e));
          return ca({}, c, d);
        }
        function pc(a) {
          a = (a = a.stateNode) && a.__reactInternalMemoizedMergedChildContext || ic;
          jc = x.current;
          v(x, a);
          v(z, z.current);
          return true;
        }
        function qc(a, b, c) {
          var d = a.stateNode;
          if (!d) throw Error(n(169));
          c ? (a = nc(a, b, jc), d.__reactInternalMemoizedMergedChildContext = a, p(z), p(x), v(x, a)) : p(z);
          v(z, c);
        }
        var sc = Math.clz32 ? Math.clz32 : rc, tc = Math.log, uc = Math.LN2;
        function rc(a) {
          a >>>= 0;
          return 0 === a ? 32 : 31 - (tc(a) / uc | 0) | 0;
        }
        var vc = 64, wc = 4194304;
        function xc(a) {
          switch (a & -a) {
            case 1:
              return 1;
            case 2:
              return 2;
            case 4:
              return 4;
            case 8:
              return 8;
            case 16:
              return 16;
            case 32:
              return 32;
            case 64:
            case 128:
            case 256:
            case 512:
            case 1024:
            case 2048:
            case 4096:
            case 8192:
            case 16384:
            case 32768:
            case 65536:
            case 131072:
            case 262144:
            case 524288:
            case 1048576:
            case 2097152:
              return a & 4194240;
            case 4194304:
            case 8388608:
            case 16777216:
            case 33554432:
            case 67108864:
              return a & 130023424;
            case 134217728:
              return 134217728;
            case 268435456:
              return 268435456;
            case 536870912:
              return 536870912;
            case 1073741824:
              return 1073741824;
            default:
              return a;
          }
        }
        function yc(a, b) {
          var c = a.pendingLanes;
          if (0 === c) return 0;
          var d = 0, e = a.suspendedLanes, f = a.pingedLanes, g = c & 268435455;
          if (0 !== g) {
            var h = g & ~e;
            0 !== h ? d = xc(h) : (f &= g, 0 !== f && (d = xc(f)));
          } else g = c & ~e, 0 !== g ? d = xc(g) : 0 !== f && (d = xc(f));
          if (0 === d) return 0;
          if (0 !== b && b !== d && 0 === (b & e) && (e = d & -d, f = b & -b, e >= f || 16 === e && 0 !== (f & 4194240))) return b;
          0 !== (d & 4) && (d |= c & 16);
          b = a.entangledLanes;
          if (0 !== b) for (a = a.entanglements, b &= d; 0 < b; ) c = 31 - sc(b), e = 1 << c, d |= a[c], b &= ~e;
          return d;
        }
        function zc(a, b) {
          switch (a) {
            case 1:
            case 2:
            case 4:
              return b + 250;
            case 8:
            case 16:
            case 32:
            case 64:
            case 128:
            case 256:
            case 512:
            case 1024:
            case 2048:
            case 4096:
            case 8192:
            case 16384:
            case 32768:
            case 65536:
            case 131072:
            case 262144:
            case 524288:
            case 1048576:
            case 2097152:
              return b + 5e3;
            case 4194304:
            case 8388608:
            case 16777216:
            case 33554432:
            case 67108864:
              return -1;
            case 134217728:
            case 268435456:
            case 536870912:
            case 1073741824:
              return -1;
            default:
              return -1;
          }
        }
        function Ac(a, b) {
          for (var c = a.suspendedLanes, d = a.pingedLanes, e = a.expirationTimes, f = a.pendingLanes; 0 < f; ) {
            var g = 31 - sc(f), h = 1 << g, k = e[g];
            if (-1 === k) {
              if (0 === (h & c) || 0 !== (h & d)) e[g] = zc(h, b);
            } else k <= b && (a.expiredLanes |= h);
            f &= ~h;
          }
        }
        function Bc(a) {
          a = a.pendingLanes & -1073741825;
          return 0 !== a ? a : a & 1073741824 ? 1073741824 : 0;
        }
        function Cc() {
          var a = vc;
          vc <<= 1;
          0 === (vc & 4194240) && (vc = 64);
          return a;
        }
        function Dc(a) {
          for (var b = [], c = 0; 31 > c; c++) b.push(a);
          return b;
        }
        function Ec(a, b, c) {
          a.pendingLanes |= b;
          536870912 !== b && (a.suspendedLanes = 0, a.pingedLanes = 0);
          a = a.eventTimes;
          b = 31 - sc(b);
          a[b] = c;
        }
        function Fc(a, b) {
          var c = a.pendingLanes & ~b;
          a.pendingLanes = b;
          a.suspendedLanes = 0;
          a.pingedLanes = 0;
          a.expiredLanes &= b;
          a.mutableReadLanes &= b;
          a.entangledLanes &= b;
          b = a.entanglements;
          var d = a.eventTimes;
          for (a = a.expirationTimes; 0 < c; ) {
            var e = 31 - sc(c), f = 1 << e;
            b[e] = 0;
            d[e] = -1;
            a[e] = -1;
            c &= ~f;
          }
        }
        function Gc(a, b) {
          var c = a.entangledLanes |= b;
          for (a = a.entanglements; c; ) {
            var d = 31 - sc(c), e = 1 << d;
            e & b | a[d] & b && (a[d] |= b);
            c &= ~e;
          }
        }
        var C = 0;
        function Hc(a) {
          a &= -a;
          return 1 < a ? 4 < a ? 0 !== (a & 268435455) ? 16 : 536870912 : 4 : 1;
        }
        var Ic = ba.unstable_scheduleCallback, Jc = ba.unstable_cancelCallback, Kc = ba.unstable_shouldYield, Lc = ba.unstable_requestPaint, D = ba.unstable_now, Mc = ba.unstable_ImmediatePriority, Nc = ba.unstable_UserBlockingPriority, Oc = ba.unstable_NormalPriority, Pc = ba.unstable_IdlePriority, Qc = null, Rc = null;
        function Sc(a) {
          if (Rc && "function" === typeof Rc.onCommitFiberRoot) try {
            Rc.onCommitFiberRoot(Qc, a, void 0, 128 === (a.current.flags & 128));
          } catch (b) {
          }
        }
        function Tc(a, b) {
          return a === b && (0 !== a || 1 / a === 1 / b) || a !== a && b !== b;
        }
        var Uc = "function" === typeof Object.is ? Object.is : Tc, Vc = null, Wc = false, Xc = false;
        function Yc(a) {
          null === Vc ? Vc = [a] : Vc.push(a);
        }
        function Zc(a) {
          Wc = true;
          Yc(a);
        }
        function $c() {
          if (!Xc && null !== Vc) {
            Xc = true;
            var a = 0, b = C;
            try {
              var c = Vc;
              for (C = 1; a < c.length; a++) {
                var d = c[a];
                do
                  d = d(true);
                while (null !== d);
              }
              Vc = null;
              Wc = false;
            } catch (e) {
              throw null !== Vc && (Vc = Vc.slice(a + 1)), Ic(Mc, $c), e;
            } finally {
              C = b, Xc = false;
            }
          }
          return null;
        }
        var ad = da.ReactCurrentBatchConfig;
        function bd(a, b) {
          if (Uc(a, b)) return true;
          if ("object" !== typeof a || null === a || "object" !== typeof b || null === b) return false;
          var c = Object.keys(a), d = Object.keys(b);
          if (c.length !== d.length) return false;
          for (d = 0; d < c.length; d++) {
            var e = c[d];
            if (!ec.call(b, e) || !Uc(a[e], b[e])) return false;
          }
          return true;
        }
        function cd(a) {
          switch (a.tag) {
            case 5:
              return bc(a.type);
            case 16:
              return bc("Lazy");
            case 13:
              return bc("Suspense");
            case 19:
              return bc("SuspenseList");
            case 0:
            case 2:
            case 15:
              return a = dc(a.type, false), a;
            case 11:
              return a = dc(a.type.render, false), a;
            case 1:
              return a = dc(a.type, true), a;
            default:
              return "";
          }
        }
        function dd(a, b) {
          if (a && a.defaultProps) {
            b = ca({}, b);
            a = a.defaultProps;
            for (var c in a) void 0 === b[c] && (b[c] = a[c]);
            return b;
          }
          return b;
        }
        var ed = hc(null), fd = null, gd = null, hd = null;
        function id() {
          hd = gd = fd = null;
        }
        function jd(a, b, c) {
          Sa ? (v(ed, b._currentValue), b._currentValue = c) : (v(ed, b._currentValue2), b._currentValue2 = c);
        }
        function kd(a) {
          var b = ed.current;
          p(ed);
          Sa ? a._currentValue = b : a._currentValue2 = b;
        }
        function ld(a, b, c) {
          for (; null !== a; ) {
            var d = a.alternate;
            (a.childLanes & b) !== b ? (a.childLanes |= b, null !== d && (d.childLanes |= b)) : null !== d && (d.childLanes & b) !== b && (d.childLanes |= b);
            if (a === c) break;
            a = a.return;
          }
        }
        function md(a, b) {
          fd = a;
          hd = gd = null;
          a = a.dependencies;
          null !== a && null !== a.firstContext && (0 !== (a.lanes & b) && (F = true), a.firstContext = null);
        }
        function nd(a) {
          var b = Sa ? a._currentValue : a._currentValue2;
          if (hd !== a) if (a = { context: a, memoizedValue: b, next: null }, null === gd) {
            if (null === fd) throw Error(n(308));
            gd = a;
            fd.dependencies = { lanes: 0, firstContext: a };
          } else gd = gd.next = a;
          return b;
        }
        var od = null, pd = false;
        function qd(a) {
          a.updateQueue = { baseState: a.memoizedState, firstBaseUpdate: null, lastBaseUpdate: null, shared: { pending: null, interleaved: null, lanes: 0 }, effects: null };
        }
        function rd(a, b) {
          a = a.updateQueue;
          b.updateQueue === a && (b.updateQueue = { baseState: a.baseState, firstBaseUpdate: a.firstBaseUpdate, lastBaseUpdate: a.lastBaseUpdate, shared: a.shared, effects: a.effects });
        }
        function sd(a, b) {
          return { eventTime: a, lane: b, tag: 0, payload: null, callback: null, next: null };
        }
        function td(a, b) {
          var c = a.updateQueue;
          null !== c && (c = c.shared, ud(a) ? (a = c.interleaved, null === a ? (b.next = b, null === od ? od = [c] : od.push(c)) : (b.next = a.next, a.next = b), c.interleaved = b) : (a = c.pending, null === a ? b.next = b : (b.next = a.next, a.next = b), c.pending = b));
        }
        function vd(a, b, c) {
          b = b.updateQueue;
          if (null !== b && (b = b.shared, 0 !== (c & 4194240))) {
            var d = b.lanes;
            d &= a.pendingLanes;
            c |= d;
            b.lanes = c;
            Gc(a, c);
          }
        }
        function wd(a, b) {
          var c = a.updateQueue, d = a.alternate;
          if (null !== d && (d = d.updateQueue, c === d)) {
            var e = null, f = null;
            c = c.firstBaseUpdate;
            if (null !== c) {
              do {
                var g = { eventTime: c.eventTime, lane: c.lane, tag: c.tag, payload: c.payload, callback: c.callback, next: null };
                null === f ? e = f = g : f = f.next = g;
                c = c.next;
              } while (null !== c);
              null === f ? e = f = b : f = f.next = b;
            } else e = f = b;
            c = { baseState: d.baseState, firstBaseUpdate: e, lastBaseUpdate: f, shared: d.shared, effects: d.effects };
            a.updateQueue = c;
            return;
          }
          a = c.lastBaseUpdate;
          null === a ? c.firstBaseUpdate = b : a.next = b;
          c.lastBaseUpdate = b;
        }
        function xd(a, b, c, d) {
          var e = a.updateQueue;
          pd = false;
          var f = e.firstBaseUpdate, g = e.lastBaseUpdate, h = e.shared.pending;
          if (null !== h) {
            e.shared.pending = null;
            var k = h, l = k.next;
            k.next = null;
            null === g ? f = l : g.next = l;
            g = k;
            var m = a.alternate;
            null !== m && (m = m.updateQueue, h = m.lastBaseUpdate, h !== g && (null === h ? m.firstBaseUpdate = l : h.next = l, m.lastBaseUpdate = k));
          }
          if (null !== f) {
            var r = e.baseState;
            g = 0;
            m = l = k = null;
            h = f;
            do {
              var q = h.lane, B = h.eventTime;
              if ((d & q) === q) {
                null !== m && (m = m.next = {
                  eventTime: B,
                  lane: 0,
                  tag: h.tag,
                  payload: h.payload,
                  callback: h.callback,
                  next: null
                });
                a: {
                  var w = a, Z = h;
                  q = b;
                  B = c;
                  switch (Z.tag) {
                    case 1:
                      w = Z.payload;
                      if ("function" === typeof w) {
                        r = w.call(B, r, q);
                        break a;
                      }
                      r = w;
                      break a;
                    case 3:
                      w.flags = w.flags & -65537 | 128;
                    case 0:
                      w = Z.payload;
                      q = "function" === typeof w ? w.call(B, r, q) : w;
                      if (null === q || void 0 === q) break a;
                      r = ca({}, r, q);
                      break a;
                    case 2:
                      pd = true;
                  }
                }
                null !== h.callback && 0 !== h.lane && (a.flags |= 64, q = e.effects, null === q ? e.effects = [h] : q.push(h));
              } else B = { eventTime: B, lane: q, tag: h.tag, payload: h.payload, callback: h.callback, next: null }, null === m ? (l = m = B, k = r) : m = m.next = B, g |= q;
              h = h.next;
              if (null === h) if (h = e.shared.pending, null === h) break;
              else q = h, h = q.next, q.next = null, e.lastBaseUpdate = q, e.shared.pending = null;
            } while (1);
            null === m && (k = r);
            e.baseState = k;
            e.firstBaseUpdate = l;
            e.lastBaseUpdate = m;
            b = e.shared.interleaved;
            if (null !== b) {
              e = b;
              do
                g |= e.lane, e = e.next;
              while (e !== b);
            } else null === f && (e.shared.lanes = 0);
            yd |= g;
            a.lanes = g;
            a.memoizedState = r;
          }
        }
        function zd(a, b, c) {
          a = b.effects;
          b.effects = null;
          if (null !== a) for (b = 0; b < a.length; b++) {
            var d = a[b], e = d.callback;
            if (null !== e) {
              d.callback = null;
              d = c;
              if ("function" !== typeof e) throw Error(n(191, e));
              e.call(d);
            }
          }
        }
        var Ad = new aa.Component().refs;
        function Bd(a, b, c, d) {
          b = a.memoizedState;
          c = c(d, b);
          c = null === c || void 0 === c ? b : ca({}, b, c);
          a.memoizedState = c;
          0 === a.lanes && (a.updateQueue.baseState = c);
        }
        var Ed = { isMounted: function(a) {
          return (a = a._reactInternals) ? wa(a) === a : false;
        }, enqueueSetState: function(a, b, c) {
          a = a._reactInternals;
          var d = G(), e = Cd(a), f = sd(d, e);
          f.payload = b;
          void 0 !== c && null !== c && (f.callback = c);
          td(a, f);
          b = Dd(a, e, d);
          null !== b && vd(b, a, e);
        }, enqueueReplaceState: function(a, b, c) {
          a = a._reactInternals;
          var d = G(), e = Cd(a), f = sd(d, e);
          f.tag = 1;
          f.payload = b;
          void 0 !== c && null !== c && (f.callback = c);
          td(a, f);
          b = Dd(a, e, d);
          null !== b && vd(b, a, e);
        }, enqueueForceUpdate: function(a, b) {
          a = a._reactInternals;
          var c = G(), d = Cd(a), e = sd(
            c,
            d
          );
          e.tag = 2;
          void 0 !== b && null !== b && (e.callback = b);
          td(a, e);
          b = Dd(a, d, c);
          null !== b && vd(b, a, d);
        } };
        function Fd(a, b, c, d, e, f, g) {
          a = a.stateNode;
          return "function" === typeof a.shouldComponentUpdate ? a.shouldComponentUpdate(d, f, g) : b.prototype && b.prototype.isPureReactComponent ? !bd(c, d) || !bd(e, f) : true;
        }
        function Gd(a, b, c) {
          var d = false, e = ic;
          var f = b.contextType;
          "object" === typeof f && null !== f ? f = nd(f) : (e = A(b) ? jc : x.current, d = b.contextTypes, f = (d = null !== d && void 0 !== d) ? kc(a, e) : ic);
          b = new b(c, f);
          a.memoizedState = null !== b.state && void 0 !== b.state ? b.state : null;
          b.updater = Ed;
          a.stateNode = b;
          b._reactInternals = a;
          d && (a = a.stateNode, a.__reactInternalMemoizedUnmaskedChildContext = e, a.__reactInternalMemoizedMaskedChildContext = f);
          return b;
        }
        function Hd(a, b, c, d) {
          a = b.state;
          "function" === typeof b.componentWillReceiveProps && b.componentWillReceiveProps(c, d);
          "function" === typeof b.UNSAFE_componentWillReceiveProps && b.UNSAFE_componentWillReceiveProps(c, d);
          b.state !== a && Ed.enqueueReplaceState(b, b.state, null);
        }
        function Id(a, b, c, d) {
          var e = a.stateNode;
          e.props = c;
          e.state = a.memoizedState;
          e.refs = Ad;
          qd(a);
          var f = b.contextType;
          "object" === typeof f && null !== f ? e.context = nd(f) : (f = A(b) ? jc : x.current, e.context = kc(a, f));
          e.state = a.memoizedState;
          f = b.getDerivedStateFromProps;
          "function" === typeof f && (Bd(a, b, f, c), e.state = a.memoizedState);
          "function" === typeof b.getDerivedStateFromProps || "function" === typeof e.getSnapshotBeforeUpdate || "function" !== typeof e.UNSAFE_componentWillMount && "function" !== typeof e.componentWillMount || (b = e.state, "function" === typeof e.componentWillMount && e.componentWillMount(), "function" === typeof e.UNSAFE_componentWillMount && e.UNSAFE_componentWillMount(), b !== e.state && Ed.enqueueReplaceState(e, e.state, null), xd(a, c, e, d), e.state = a.memoizedState);
          "function" === typeof e.componentDidMount && (a.flags |= 4194308);
        }
        var Jd = [], Kd = 0, Ld = null, Md = 0, Nd = [], Od = 0, Pd = null, Qd = 1, Rd = "";
        function Sd(a, b) {
          Jd[Kd++] = Md;
          Jd[Kd++] = Ld;
          Ld = a;
          Md = b;
        }
        function Td(a, b, c) {
          Nd[Od++] = Qd;
          Nd[Od++] = Rd;
          Nd[Od++] = Pd;
          Pd = a;
          var d = Qd;
          a = Rd;
          var e = 32 - sc(d) - 1;
          d &= ~(1 << e);
          c += 1;
          var f = 32 - sc(b) + e;
          if (30 < f) {
            var g = e - e % 5;
            f = (d & (1 << g) - 1).toString(32);
            d >>= g;
            e -= g;
            Qd = 1 << 32 - sc(b) + e | c << e | d;
            Rd = f + a;
          } else Qd = 1 << f | c << e | d, Rd = a;
        }
        function Ud(a) {
          null !== a.return && (Sd(a, 1), Td(a, 1, 0));
        }
        function Vd(a) {
          for (; a === Ld; ) Ld = Jd[--Kd], Jd[Kd] = null, Md = Jd[--Kd], Jd[Kd] = null;
          for (; a === Pd; ) Pd = Nd[--Od], Nd[Od] = null, Rd = Nd[--Od], Nd[Od] = null, Qd = Nd[--Od], Nd[Od] = null;
        }
        var Wd = null, Xd = null, H = false, Yd = false, Zd = null;
        function $d(a, b) {
          var c = ae(5, null, null, 0);
          c.elementType = "DELETED";
          c.stateNode = b;
          c.return = a;
          b = a.deletions;
          null === b ? (a.deletions = [c], a.flags |= 16) : b.push(c);
        }
        function be(a, b) {
          switch (a.tag) {
            case 5:
              return b = Gb(b, a.type, a.pendingProps), null !== b ? (a.stateNode = b, Wd = a, Xd = Nb(b), true) : false;
            case 6:
              return b = Hb(b, a.pendingProps), null !== b ? (a.stateNode = b, Wd = a, Xd = null, true) : false;
            case 13:
              b = Ib(b);
              if (null !== b) {
                var c = null !== Pd ? { id: Qd, overflow: Rd } : null;
                a.memoizedState = { dehydrated: b, treeContext: c, retryLane: 1073741824 };
                c = ae(18, null, null, 0);
                c.stateNode = b;
                c.return = a;
                a.child = c;
                Wd = a;
                Xd = null;
                return true;
              }
              return false;
            default:
              return false;
          }
        }
        function ce(a) {
          return 0 !== (a.mode & 1) && 0 === (a.flags & 128);
        }
        function de(a) {
          if (H) {
            var b = Xd;
            if (b) {
              var c = b;
              if (!be(a, b)) {
                if (ce(a)) throw Error(n(418));
                b = Mb(c);
                var d = Wd;
                b && be(a, b) ? $d(d, c) : (a.flags = a.flags & -4097 | 2, H = false, Wd = a);
              }
            } else {
              if (ce(a)) throw Error(n(418));
              a.flags = a.flags & -4097 | 2;
              H = false;
              Wd = a;
            }
          }
        }
        function ee(a) {
          for (a = a.return; null !== a && 5 !== a.tag && 3 !== a.tag && 13 !== a.tag; ) a = a.return;
          Wd = a;
        }
        function fe(a) {
          if (!Va || a !== Wd) return false;
          if (!H) return ee(a), H = true, false;
          if (3 !== a.tag && (5 !== a.tag || Yb(a.type) && !Na(a.type, a.memoizedProps))) {
            var b = Xd;
            if (b) {
              if (ce(a)) {
                for (a = Xd; a; ) a = Mb(a);
                throw Error(n(418));
              }
              for (; b; ) $d(a, b), b = Mb(b);
            }
          }
          ee(a);
          if (13 === a.tag) {
            if (!Va) throw Error(n(316));
            a = a.memoizedState;
            a = null !== a ? a.dehydrated : null;
            if (!a) throw Error(n(317));
            Xd = Tb(a);
          } else Xd = Wd ? Mb(a.stateNode) : null;
          return true;
        }
        function ge() {
          Va && (Xd = Wd = null, Yd = H = false);
        }
        function he(a) {
          null === Zd ? Zd = [a] : Zd.push(a);
        }
        function ie(a, b, c) {
          a = c.ref;
          if (null !== a && "function" !== typeof a && "object" !== typeof a) {
            if (c._owner) {
              c = c._owner;
              if (c) {
                if (1 !== c.tag) throw Error(n(309));
                var d = c.stateNode;
              }
              if (!d) throw Error(n(147, a));
              var e = d, f = "" + a;
              if (null !== b && null !== b.ref && "function" === typeof b.ref && b.ref._stringRef === f) return b.ref;
              b = function(a2) {
                var b2 = e.refs;
                b2 === Ad && (b2 = e.refs = {});
                null === a2 ? delete b2[f] : b2[f] = a2;
              };
              b._stringRef = f;
              return b;
            }
            if ("string" !== typeof a) throw Error(n(284));
            if (!c._owner) throw Error(n(290, a));
          }
          return a;
        }
        function je(a, b) {
          a = Object.prototype.toString.call(b);
          throw Error(n(31, "[object Object]" === a ? "object with keys {" + Object.keys(b).join(", ") + "}" : a));
        }
        function ke(a) {
          var b = a._init;
          return b(a._payload);
        }
        function le(a) {
          function b(b2, c2) {
            if (a) {
              var d2 = b2.deletions;
              null === d2 ? (b2.deletions = [c2], b2.flags |= 16) : d2.push(c2);
            }
          }
          function c(c2, d2) {
            if (!a) return null;
            for (; null !== d2; ) b(c2, d2), d2 = d2.sibling;
            return null;
          }
          function d(a2, b2) {
            for (a2 = /* @__PURE__ */ new Map(); null !== b2; ) null !== b2.key ? a2.set(b2.key, b2) : a2.set(b2.index, b2), b2 = b2.sibling;
            return a2;
          }
          function e(a2, b2) {
            a2 = me(a2, b2);
            a2.index = 0;
            a2.sibling = null;
            return a2;
          }
          function f(b2, c2, d2) {
            b2.index = d2;
            if (!a) return b2.flags |= 1048576, c2;
            d2 = b2.alternate;
            if (null !== d2) return d2 = d2.index, d2 < c2 ? (b2.flags |= 2, c2) : d2;
            b2.flags |= 2;
            return c2;
          }
          function g(b2) {
            a && null === b2.alternate && (b2.flags |= 2);
            return b2;
          }
          function h(a2, b2, c2, d2) {
            if (null === b2 || 6 !== b2.tag) return b2 = ne(c2, a2.mode, d2), b2.return = a2, b2;
            b2 = e(b2, c2);
            b2.return = a2;
            return b2;
          }
          function k(a2, b2, c2, d2) {
            var f2 = c2.type;
            if (f2 === ha) return m(a2, b2, c2.props.children, d2, c2.key);
            if (null !== b2 && (b2.elementType === f2 || "object" === typeof f2 && null !== f2 && f2.$$typeof === qa && ke(f2) === b2.type)) return d2 = e(b2, c2.props), d2.ref = ie(a2, b2, c2), d2.return = a2, d2;
            d2 = oe(c2.type, c2.key, c2.props, null, a2.mode, d2);
            d2.ref = ie(a2, b2, c2);
            d2.return = a2;
            return d2;
          }
          function l(a2, b2, c2, d2) {
            if (null === b2 || 4 !== b2.tag || b2.stateNode.containerInfo !== c2.containerInfo || b2.stateNode.implementation !== c2.implementation) return b2 = pe(c2, a2.mode, d2), b2.return = a2, b2;
            b2 = e(b2, c2.children || []);
            b2.return = a2;
            return b2;
          }
          function m(a2, b2, c2, d2, f2) {
            if (null === b2 || 7 !== b2.tag) return b2 = qe(c2, a2.mode, d2, f2), b2.return = a2, b2;
            b2 = e(b2, c2);
            b2.return = a2;
            return b2;
          }
          function r(a2, b2, c2) {
            if ("string" === typeof b2 && "" !== b2 || "number" === typeof b2) return b2 = ne("" + b2, a2.mode, c2), b2.return = a2, b2;
            if ("object" === typeof b2 && null !== b2) {
              switch (b2.$$typeof) {
                case ea:
                  return c2 = oe(b2.type, b2.key, b2.props, null, a2.mode, c2), c2.ref = ie(a2, null, b2), c2.return = a2, c2;
                case fa:
                  return b2 = pe(b2, a2.mode, c2), b2.return = a2, b2;
                case qa:
                  var d2 = b2._init;
                  return r(a2, d2(b2._payload), c2);
              }
              if (Da(b2) || ta(b2)) return b2 = qe(b2, a2.mode, c2, null), b2.return = a2, b2;
              je(a2, b2);
            }
            return null;
          }
          function q(a2, b2, c2, d2) {
            var e2 = null !== b2 ? b2.key : null;
            if ("string" === typeof c2 && "" !== c2 || "number" === typeof c2) return null !== e2 ? null : h(a2, b2, "" + c2, d2);
            if ("object" === typeof c2 && null !== c2) {
              switch (c2.$$typeof) {
                case ea:
                  return c2.key === e2 ? k(a2, b2, c2, d2) : null;
                case fa:
                  return c2.key === e2 ? l(a2, b2, c2, d2) : null;
                case qa:
                  return e2 = c2._init, q(
                    a2,
                    b2,
                    e2(c2._payload),
                    d2
                  );
              }
              if (Da(c2) || ta(c2)) return null !== e2 ? null : m(a2, b2, c2, d2, null);
              je(a2, c2);
            }
            return null;
          }
          function B(a2, b2, c2, d2, e2) {
            if ("string" === typeof d2 && "" !== d2 || "number" === typeof d2) return a2 = a2.get(c2) || null, h(b2, a2, "" + d2, e2);
            if ("object" === typeof d2 && null !== d2) {
              switch (d2.$$typeof) {
                case ea:
                  return a2 = a2.get(null === d2.key ? c2 : d2.key) || null, k(b2, a2, d2, e2);
                case fa:
                  return a2 = a2.get(null === d2.key ? c2 : d2.key) || null, l(b2, a2, d2, e2);
                case qa:
                  var f2 = d2._init;
                  return B(a2, b2, c2, f2(d2._payload), e2);
              }
              if (Da(d2) || ta(d2)) return a2 = a2.get(c2) || null, m(b2, a2, d2, e2, null);
              je(b2, d2);
            }
            return null;
          }
          function w(e2, g2, h2, k2) {
            for (var l2 = null, m2 = null, u = g2, t = g2 = 0, E = null; null !== u && t < h2.length; t++) {
              u.index > t ? (E = u, u = null) : E = u.sibling;
              var y = q(e2, u, h2[t], k2);
              if (null === y) {
                null === u && (u = E);
                break;
              }
              a && u && null === y.alternate && b(e2, u);
              g2 = f(y, g2, t);
              null === m2 ? l2 = y : m2.sibling = y;
              m2 = y;
              u = E;
            }
            if (t === h2.length) return c(e2, u), H && Sd(e2, t), l2;
            if (null === u) {
              for (; t < h2.length; t++) u = r(e2, h2[t], k2), null !== u && (g2 = f(u, g2, t), null === m2 ? l2 = u : m2.sibling = u, m2 = u);
              H && Sd(e2, t);
              return l2;
            }
            for (u = d(e2, u); t < h2.length; t++) E = B(u, e2, t, h2[t], k2), null !== E && (a && null !== E.alternate && u.delete(null === E.key ? t : E.key), g2 = f(E, g2, t), null === m2 ? l2 = E : m2.sibling = E, m2 = E);
            a && u.forEach(function(a2) {
              return b(e2, a2);
            });
            H && Sd(e2, t);
            return l2;
          }
          function Z(e2, g2, h2, k2) {
            var l2 = ta(h2);
            if ("function" !== typeof l2) throw Error(n(150));
            h2 = l2.call(h2);
            if (null == h2) throw Error(n(151));
            for (var u = l2 = null, m2 = g2, t = g2 = 0, E = null, y = h2.next(); null !== m2 && !y.done; t++, y = h2.next()) {
              m2.index > t ? (E = m2, m2 = null) : E = m2.sibling;
              var w2 = q(e2, m2, y.value, k2);
              if (null === w2) {
                null === m2 && (m2 = E);
                break;
              }
              a && m2 && null === w2.alternate && b(e2, m2);
              g2 = f(w2, g2, t);
              null === u ? l2 = w2 : u.sibling = w2;
              u = w2;
              m2 = E;
            }
            if (y.done) return c(
              e2,
              m2
            ), H && Sd(e2, t), l2;
            if (null === m2) {
              for (; !y.done; t++, y = h2.next()) y = r(e2, y.value, k2), null !== y && (g2 = f(y, g2, t), null === u ? l2 = y : u.sibling = y, u = y);
              H && Sd(e2, t);
              return l2;
            }
            for (m2 = d(e2, m2); !y.done; t++, y = h2.next()) y = B(m2, e2, t, y.value, k2), null !== y && (a && null !== y.alternate && m2.delete(null === y.key ? t : y.key), g2 = f(y, g2, t), null === u ? l2 = y : u.sibling = y, u = y);
            a && m2.forEach(function(a2) {
              return b(e2, a2);
            });
            H && Sd(e2, t);
            return l2;
          }
          function za(a2, d2, f2, h2) {
            "object" === typeof f2 && null !== f2 && f2.type === ha && null === f2.key && (f2 = f2.props.children);
            if ("object" === typeof f2 && null !== f2) {
              switch (f2.$$typeof) {
                case ea:
                  a: {
                    for (var k2 = f2.key, l2 = d2; null !== l2; ) {
                      if (l2.key === k2) {
                        k2 = f2.type;
                        if (k2 === ha) {
                          if (7 === l2.tag) {
                            c(a2, l2.sibling);
                            d2 = e(l2, f2.props.children);
                            d2.return = a2;
                            a2 = d2;
                            break a;
                          }
                        } else if (l2.elementType === k2 || "object" === typeof k2 && null !== k2 && k2.$$typeof === qa && ke(k2) === l2.type) {
                          c(a2, l2.sibling);
                          d2 = e(l2, f2.props);
                          d2.ref = ie(a2, l2, f2);
                          d2.return = a2;
                          a2 = d2;
                          break a;
                        }
                        c(a2, l2);
                        break;
                      } else b(a2, l2);
                      l2 = l2.sibling;
                    }
                    f2.type === ha ? (d2 = qe(f2.props.children, a2.mode, h2, f2.key), d2.return = a2, a2 = d2) : (h2 = oe(f2.type, f2.key, f2.props, null, a2.mode, h2), h2.ref = ie(a2, d2, f2), h2.return = a2, a2 = h2);
                  }
                  return g(a2);
                case fa:
                  a: {
                    for (l2 = f2.key; null !== d2; ) {
                      if (d2.key === l2) if (4 === d2.tag && d2.stateNode.containerInfo === f2.containerInfo && d2.stateNode.implementation === f2.implementation) {
                        c(a2, d2.sibling);
                        d2 = e(d2, f2.children || []);
                        d2.return = a2;
                        a2 = d2;
                        break a;
                      } else {
                        c(a2, d2);
                        break;
                      }
                      else b(a2, d2);
                      d2 = d2.sibling;
                    }
                    d2 = pe(f2, a2.mode, h2);
                    d2.return = a2;
                    a2 = d2;
                  }
                  return g(a2);
                case qa:
                  return l2 = f2._init, za(a2, d2, l2(f2._payload), h2);
              }
              if (Da(f2)) return w(a2, d2, f2, h2);
              if (ta(f2)) return Z(a2, d2, f2, h2);
              je(a2, f2);
            }
            return "string" === typeof f2 && "" !== f2 || "number" === typeof f2 ? (f2 = "" + f2, null !== d2 && 6 === d2.tag ? (c(a2, d2.sibling), d2 = e(d2, f2), d2.return = a2, a2 = d2) : (c(a2, d2), d2 = ne(f2, a2.mode, h2), d2.return = a2, a2 = d2), g(a2)) : c(a2, d2);
          }
          return za;
        }
        var re = le(true), se = le(false), te = {}, ue = hc(te), ve = hc(te), we = hc(te);
        function xe(a) {
          if (a === te) throw Error(n(174));
          return a;
        }
        function ye(a, b) {
          v(we, b);
          v(ve, a);
          v(ue, te);
          a = Fa(b);
          p(ue);
          v(ue, a);
        }
        function ze() {
          p(ue);
          p(ve);
          p(we);
        }
        function Ae(a) {
          var b = xe(we.current), c = xe(ue.current);
          b = Ga(c, a.type, b);
          c !== b && (v(ve, a), v(ue, b));
        }
        function Be(a) {
          ve.current === a && (p(ue), p(ve));
        }
        var I = hc(0);
        function Ce(a) {
          for (var b = a; null !== b; ) {
            if (13 === b.tag) {
              var c = b.memoizedState;
              if (null !== c && (c = c.dehydrated, null === c || Jb(c) || Kb(c))) return b;
            } else if (19 === b.tag && void 0 !== b.memoizedProps.revealOrder) {
              if (0 !== (b.flags & 128)) return b;
            } else if (null !== b.child) {
              b.child.return = b;
              b = b.child;
              continue;
            }
            if (b === a) break;
            for (; null === b.sibling; ) {
              if (null === b.return || b.return === a) return null;
              b = b.return;
            }
            b.sibling.return = b.return;
            b = b.sibling;
          }
          return null;
        }
        var De = [];
        function Ee() {
          for (var a = 0; a < De.length; a++) {
            var b = De[a];
            Sa ? b._workInProgressVersionPrimary = null : b._workInProgressVersionSecondary = null;
          }
          De.length = 0;
        }
        var Fe = da.ReactCurrentDispatcher, Ge = da.ReactCurrentBatchConfig, He = 0, J = null, K = null, L = null, Ie = false, Je = false, Ke = 0, Le = 0;
        function M() {
          throw Error(n(321));
        }
        function Me(a, b) {
          if (null === b) return false;
          for (var c = 0; c < b.length && c < a.length; c++) if (!Uc(a[c], b[c])) return false;
          return true;
        }
        function Ne(a, b, c, d, e, f) {
          He = f;
          J = b;
          b.memoizedState = null;
          b.updateQueue = null;
          b.lanes = 0;
          Fe.current = null === a || null === a.memoizedState ? Oe : Pe;
          a = c(d, e);
          if (Je) {
            f = 0;
            do {
              Je = false;
              Ke = 0;
              if (25 <= f) throw Error(n(301));
              f += 1;
              L = K = null;
              b.updateQueue = null;
              Fe.current = Qe;
              a = c(d, e);
            } while (Je);
          }
          Fe.current = Re;
          b = null !== K && null !== K.next;
          He = 0;
          L = K = J = null;
          Ie = false;
          if (b) throw Error(n(300));
          return a;
        }
        function Se() {
          var a = 0 !== Ke;
          Ke = 0;
          return a;
        }
        function Te() {
          var a = { memoizedState: null, baseState: null, baseQueue: null, queue: null, next: null };
          null === L ? J.memoizedState = L = a : L = L.next = a;
          return L;
        }
        function Ue() {
          if (null === K) {
            var a = J.alternate;
            a = null !== a ? a.memoizedState : null;
          } else a = K.next;
          var b = null === L ? J.memoizedState : L.next;
          if (null !== b) L = b, K = a;
          else {
            if (null === a) throw Error(n(310));
            K = a;
            a = { memoizedState: K.memoizedState, baseState: K.baseState, baseQueue: K.baseQueue, queue: K.queue, next: null };
            null === L ? J.memoizedState = L = a : L = L.next = a;
          }
          return L;
        }
        function Ve(a, b) {
          return "function" === typeof b ? b(a) : b;
        }
        function We(a) {
          var b = Ue(), c = b.queue;
          if (null === c) throw Error(n(311));
          c.lastRenderedReducer = a;
          var d = K, e = d.baseQueue, f = c.pending;
          if (null !== f) {
            if (null !== e) {
              var g = e.next;
              e.next = f.next;
              f.next = g;
            }
            d.baseQueue = e = f;
            c.pending = null;
          }
          if (null !== e) {
            f = e.next;
            d = d.baseState;
            var h = g = null, k = null, l = f;
            do {
              var m = l.lane;
              if ((He & m) === m) null !== k && (k = k.next = { lane: 0, action: l.action, hasEagerState: l.hasEagerState, eagerState: l.eagerState, next: null }), d = l.hasEagerState ? l.eagerState : a(d, l.action);
              else {
                var r = {
                  lane: m,
                  action: l.action,
                  hasEagerState: l.hasEagerState,
                  eagerState: l.eagerState,
                  next: null
                };
                null === k ? (h = k = r, g = d) : k = k.next = r;
                J.lanes |= m;
                yd |= m;
              }
              l = l.next;
            } while (null !== l && l !== f);
            null === k ? g = d : k.next = h;
            Uc(d, b.memoizedState) || (F = true);
            b.memoizedState = d;
            b.baseState = g;
            b.baseQueue = k;
            c.lastRenderedState = d;
          }
          a = c.interleaved;
          if (null !== a) {
            e = a;
            do
              f = e.lane, J.lanes |= f, yd |= f, e = e.next;
            while (e !== a);
          } else null === e && (c.lanes = 0);
          return [b.memoizedState, c.dispatch];
        }
        function Xe(a) {
          var b = Ue(), c = b.queue;
          if (null === c) throw Error(n(311));
          c.lastRenderedReducer = a;
          var d = c.dispatch, e = c.pending, f = b.memoizedState;
          if (null !== e) {
            c.pending = null;
            var g = e = e.next;
            do
              f = a(f, g.action), g = g.next;
            while (g !== e);
            Uc(f, b.memoizedState) || (F = true);
            b.memoizedState = f;
            null === b.baseQueue && (b.baseState = f);
            c.lastRenderedState = f;
          }
          return [f, d];
        }
        function Ye() {
        }
        function Ze(a, b) {
          var c = J, d = Ue(), e = b(), f = !Uc(d.memoizedState, e);
          f && (d.memoizedState = e, F = true);
          d = d.queue;
          $e(af.bind(null, c, d, a), [a]);
          if (d.getSnapshot !== b || f || null !== L && L.memoizedState.tag & 1) {
            c.flags |= 2048;
            bf(9, cf.bind(null, c, d, e, b), void 0, null);
            if (null === N) throw Error(n(349));
            0 !== (He & 30) || df(c, b, e);
          }
          return e;
        }
        function df(a, b, c) {
          a.flags |= 16384;
          a = { getSnapshot: b, value: c };
          b = J.updateQueue;
          null === b ? (b = { lastEffect: null, stores: null }, J.updateQueue = b, b.stores = [a]) : (c = b.stores, null === c ? b.stores = [a] : c.push(a));
        }
        function cf(a, b, c, d) {
          b.value = c;
          b.getSnapshot = d;
          ef(b) && Dd(a, 1, -1);
        }
        function af(a, b, c) {
          return c(function() {
            ef(b) && Dd(a, 1, -1);
          });
        }
        function ef(a) {
          var b = a.getSnapshot;
          a = a.value;
          try {
            var c = b();
            return !Uc(a, c);
          } catch (d) {
            return true;
          }
        }
        function ff(a) {
          var b = Te();
          "function" === typeof a && (a = a());
          b.memoizedState = b.baseState = a;
          a = { pending: null, interleaved: null, lanes: 0, dispatch: null, lastRenderedReducer: Ve, lastRenderedState: a };
          b.queue = a;
          a = a.dispatch = gf.bind(null, J, a);
          return [b.memoizedState, a];
        }
        function bf(a, b, c, d) {
          a = { tag: a, create: b, destroy: c, deps: d, next: null };
          b = J.updateQueue;
          null === b ? (b = { lastEffect: null, stores: null }, J.updateQueue = b, b.lastEffect = a.next = a) : (c = b.lastEffect, null === c ? b.lastEffect = a.next = a : (d = c.next, c.next = a, a.next = d, b.lastEffect = a));
          return a;
        }
        function hf() {
          return Ue().memoizedState;
        }
        function jf(a, b, c, d) {
          var e = Te();
          J.flags |= a;
          e.memoizedState = bf(1 | b, c, void 0, void 0 === d ? null : d);
        }
        function kf(a, b, c, d) {
          var e = Ue();
          d = void 0 === d ? null : d;
          var f = void 0;
          if (null !== K) {
            var g = K.memoizedState;
            f = g.destroy;
            if (null !== d && Me(d, g.deps)) {
              e.memoizedState = bf(b, c, f, d);
              return;
            }
          }
          J.flags |= a;
          e.memoizedState = bf(1 | b, c, f, d);
        }
        function lf(a, b) {
          return jf(8390656, 8, a, b);
        }
        function $e(a, b) {
          return kf(2048, 8, a, b);
        }
        function mf(a, b) {
          return kf(4, 2, a, b);
        }
        function nf(a, b) {
          return kf(4, 4, a, b);
        }
        function of(a, b) {
          if ("function" === typeof b) return a = a(), b(a), function() {
            b(null);
          };
          if (null !== b && void 0 !== b) return a = a(), b.current = a, function() {
            b.current = null;
          };
        }
        function pf(a, b, c) {
          c = null !== c && void 0 !== c ? c.concat([a]) : null;
          return kf(4, 4, of.bind(null, b, a), c);
        }
        function qf() {
        }
        function rf(a, b) {
          var c = Ue();
          b = void 0 === b ? null : b;
          var d = c.memoizedState;
          if (null !== d && null !== b && Me(b, d[1])) return d[0];
          c.memoizedState = [a, b];
          return a;
        }
        function sf(a, b) {
          var c = Ue();
          b = void 0 === b ? null : b;
          var d = c.memoizedState;
          if (null !== d && null !== b && Me(b, d[1])) return d[0];
          a = a();
          c.memoizedState = [a, b];
          return a;
        }
        function tf(a, b, c) {
          if (0 === (He & 21)) return a.baseState && (a.baseState = false, F = true), a.memoizedState = c;
          Uc(c, b) || (c = Cc(), J.lanes |= c, yd |= c, a.baseState = true);
          return b;
        }
        function uf(a, b) {
          var c = C;
          C = 0 !== c && 4 > c ? c : 4;
          a(true);
          var d = Ge.transition;
          Ge.transition = {};
          try {
            a(false), b();
          } finally {
            C = c, Ge.transition = d;
          }
        }
        function vf() {
          return Ue().memoizedState;
        }
        function wf(a, b, c) {
          var d = Cd(a);
          c = { lane: d, action: c, hasEagerState: false, eagerState: null, next: null };
          xf(a) ? yf(b, c) : (zf(a, b, c), c = G(), a = Dd(a, d, c), null !== a && Af(a, b, d));
        }
        function gf(a, b, c) {
          var d = Cd(a), e = { lane: d, action: c, hasEagerState: false, eagerState: null, next: null };
          if (xf(a)) yf(b, e);
          else {
            zf(a, b, e);
            var f = a.alternate;
            if (0 === a.lanes && (null === f || 0 === f.lanes) && (f = b.lastRenderedReducer, null !== f)) try {
              var g = b.lastRenderedState, h = f(g, c);
              e.hasEagerState = true;
              e.eagerState = h;
              if (Uc(h, g)) return;
            } catch (k) {
            } finally {
            }
            c = G();
            a = Dd(a, d, c);
            null !== a && Af(a, b, d);
          }
        }
        function xf(a) {
          var b = a.alternate;
          return a === J || null !== b && b === J;
        }
        function yf(a, b) {
          Je = Ie = true;
          var c = a.pending;
          null === c ? b.next = b : (b.next = c.next, c.next = b);
          a.pending = b;
        }
        function zf(a, b, c) {
          ud(a) ? (a = b.interleaved, null === a ? (c.next = c, null === od ? od = [b] : od.push(b)) : (c.next = a.next, a.next = c), b.interleaved = c) : (a = b.pending, null === a ? c.next = c : (c.next = a.next, a.next = c), b.pending = c);
        }
        function Af(a, b, c) {
          if (0 !== (c & 4194240)) {
            var d = b.lanes;
            d &= a.pendingLanes;
            c |= d;
            b.lanes = c;
            Gc(a, c);
          }
        }
        var Re = { readContext: nd, useCallback: M, useContext: M, useEffect: M, useImperativeHandle: M, useInsertionEffect: M, useLayoutEffect: M, useMemo: M, useReducer: M, useRef: M, useState: M, useDebugValue: M, useDeferredValue: M, useTransition: M, useMutableSource: M, useSyncExternalStore: M, useId: M, unstable_isNewReconciler: false }, Oe = { readContext: nd, useCallback: function(a, b) {
          Te().memoizedState = [a, void 0 === b ? null : b];
          return a;
        }, useContext: nd, useEffect: lf, useImperativeHandle: function(a, b, c) {
          c = null !== c && void 0 !== c ? c.concat([a]) : null;
          return jf(
            4194308,
            4,
            of.bind(null, b, a),
            c
          );
        }, useLayoutEffect: function(a, b) {
          return jf(4194308, 4, a, b);
        }, useInsertionEffect: function(a, b) {
          return jf(4, 2, a, b);
        }, useMemo: function(a, b) {
          var c = Te();
          b = void 0 === b ? null : b;
          a = a();
          c.memoizedState = [a, b];
          return a;
        }, useReducer: function(a, b, c) {
          var d = Te();
          b = void 0 !== c ? c(b) : b;
          d.memoizedState = d.baseState = b;
          a = { pending: null, interleaved: null, lanes: 0, dispatch: null, lastRenderedReducer: a, lastRenderedState: b };
          d.queue = a;
          a = a.dispatch = wf.bind(null, J, a);
          return [d.memoizedState, a];
        }, useRef: function(a) {
          var b = Te();
          a = { current: a };
          return b.memoizedState = a;
        }, useState: ff, useDebugValue: qf, useDeferredValue: function(a) {
          return Te().memoizedState = a;
        }, useTransition: function() {
          var a = ff(false), b = a[0];
          a = uf.bind(null, a[1]);
          Te().memoizedState = a;
          return [b, a];
        }, useMutableSource: function() {
        }, useSyncExternalStore: function(a, b, c) {
          var d = J, e = Te();
          if (H) {
            if (void 0 === c) throw Error(n(407));
            c = c();
          } else {
            c = b();
            if (null === N) throw Error(n(349));
            0 !== (He & 30) || df(d, b, c);
          }
          e.memoizedState = c;
          var f = { value: c, getSnapshot: b };
          e.queue = f;
          lf(af.bind(
            null,
            d,
            f,
            a
          ), [a]);
          d.flags |= 2048;
          bf(9, cf.bind(null, d, f, c, b), void 0, null);
          return c;
        }, useId: function() {
          var a = Te(), b = N.identifierPrefix;
          if (H) {
            var c = Rd;
            var d = Qd;
            c = (d & ~(1 << 32 - sc(d) - 1)).toString(32) + c;
            b = ":" + b + "R" + c;
            c = Ke++;
            0 < c && (b += "H" + c.toString(32));
            b += ":";
          } else c = Le++, b = ":" + b + "r" + c.toString(32) + ":";
          return a.memoizedState = b;
        }, unstable_isNewReconciler: false }, Pe = {
          readContext: nd,
          useCallback: rf,
          useContext: nd,
          useEffect: $e,
          useImperativeHandle: pf,
          useInsertionEffect: mf,
          useLayoutEffect: nf,
          useMemo: sf,
          useReducer: We,
          useRef: hf,
          useState: function() {
            return We(Ve);
          },
          useDebugValue: qf,
          useDeferredValue: function(a) {
            var b = Ue();
            return tf(b, K.memoizedState, a);
          },
          useTransition: function() {
            var a = We(Ve)[0], b = Ue().memoizedState;
            return [a, b];
          },
          useMutableSource: Ye,
          useSyncExternalStore: Ze,
          useId: vf,
          unstable_isNewReconciler: false
        }, Qe = { readContext: nd, useCallback: rf, useContext: nd, useEffect: $e, useImperativeHandle: pf, useInsertionEffect: mf, useLayoutEffect: nf, useMemo: sf, useReducer: Xe, useRef: hf, useState: function() {
          return Xe(Ve);
        }, useDebugValue: qf, useDeferredValue: function(a) {
          var b = Ue();
          return null === K ? b.memoizedState = a : tf(b, K.memoizedState, a);
        }, useTransition: function() {
          var a = Xe(Ve)[0], b = Ue().memoizedState;
          return [a, b];
        }, useMutableSource: Ye, useSyncExternalStore: Ze, useId: vf, unstable_isNewReconciler: false };
        function Bf(a, b) {
          try {
            var c = "", d = b;
            do
              c += cd(d), d = d.return;
            while (d);
            var e = c;
          } catch (f) {
            e = "\nError generating stack: " + f.message + "\n" + f.stack;
          }
          return { value: a, source: b, stack: e };
        }
        function Cf(a, b) {
          try {
            console.error(b.value);
          } catch (c) {
            setTimeout(function() {
              throw c;
            });
          }
        }
        var Df = "function" === typeof WeakMap ? WeakMap : Map;
        function Ef(a, b, c) {
          c = sd(-1, c);
          c.tag = 3;
          c.payload = { element: null };
          var d = b.value;
          c.callback = function() {
            Ff || (Ff = true, Gf = d);
            Cf(a, b);
          };
          return c;
        }
        function Hf(a, b, c) {
          c = sd(-1, c);
          c.tag = 3;
          var d = a.type.getDerivedStateFromError;
          if ("function" === typeof d) {
            var e = b.value;
            c.payload = function() {
              return d(e);
            };
            c.callback = function() {
              Cf(a, b);
            };
          }
          var f = a.stateNode;
          null !== f && "function" === typeof f.componentDidCatch && (c.callback = function() {
            Cf(a, b);
            "function" !== typeof d && (null === If ? If = /* @__PURE__ */ new Set([this]) : If.add(this));
            var c2 = b.stack;
            this.componentDidCatch(b.value, { componentStack: null !== c2 ? c2 : "" });
          });
          return c;
        }
        function Jf(a, b, c) {
          var d = a.pingCache;
          if (null === d) {
            d = a.pingCache = new Df();
            var e = /* @__PURE__ */ new Set();
            d.set(b, e);
          } else e = d.get(b), void 0 === e && (e = /* @__PURE__ */ new Set(), d.set(b, e));
          e.has(c) || (e.add(c), a = Kf.bind(null, a, b, c), b.then(a, a));
        }
        function Lf(a) {
          do {
            var b;
            if (b = 13 === a.tag) b = a.memoizedState, b = null !== b ? null !== b.dehydrated ? true : false : true;
            if (b) return a;
            a = a.return;
          } while (null !== a);
          return null;
        }
        function Mf(a, b, c, d, e) {
          if (0 === (a.mode & 1)) return a === b ? a.flags |= 65536 : (a.flags |= 128, c.flags |= 131072, c.flags &= -52805, 1 === c.tag && (null === c.alternate ? c.tag = 17 : (b = sd(-1, 1), b.tag = 2, td(c, b))), c.lanes |= 1), a;
          a.flags |= 65536;
          a.lanes = e;
          return a;
        }
        function Nf(a) {
          a.flags |= 4;
        }
        function Of(a, b) {
          if (null !== a && a.child === b.child) return true;
          if (0 !== (b.flags & 16)) return false;
          for (a = b.child; null !== a; ) {
            if (0 !== (a.flags & 12854) || 0 !== (a.subtreeFlags & 12854)) return false;
            a = a.sibling;
          }
          return true;
        }
        var Pf, Qf, Rf, Sf;
        if (Ta) Pf = function(a, b) {
          for (var c = b.child; null !== c; ) {
            if (5 === c.tag || 6 === c.tag) Ka(a, c.stateNode);
            else if (4 !== c.tag && null !== c.child) {
              c.child.return = c;
              c = c.child;
              continue;
            }
            if (c === b) break;
            for (; null === c.sibling; ) {
              if (null === c.return || c.return === b) return;
              c = c.return;
            }
            c.sibling.return = c.return;
            c = c.sibling;
          }
        }, Qf = function() {
        }, Rf = function(a, b, c, d, e) {
          a = a.memoizedProps;
          if (a !== d) {
            var f = b.stateNode, g = xe(ue.current);
            c = Ma(f, c, a, d, e, g);
            (b.updateQueue = c) && Nf(b);
          }
        }, Sf = function(a, b, c, d) {
          c !== d && Nf(b);
        };
        else if (Ua) {
          Pf = function(a, b, c, d) {
            for (var e = b.child; null !== e; ) {
              if (5 === e.tag) {
                var f = e.stateNode;
                c && d && (f = Eb(f, e.type, e.memoizedProps, e));
                Ka(a, f);
              } else if (6 === e.tag) f = e.stateNode, c && d && (f = Fb(f, e.memoizedProps, e)), Ka(a, f);
              else if (4 !== e.tag) {
                if (22 === e.tag && null !== e.memoizedState) f = e.child, null !== f && (f.return = e), Pf(a, e, true, true);
                else if (null !== e.child) {
                  e.child.return = e;
                  e = e.child;
                  continue;
                }
              }
              if (e === b) break;
              for (; null === e.sibling; ) {
                if (null === e.return || e.return === b) return;
                e = e.return;
              }
              e.sibling.return = e.return;
              e = e.sibling;
            }
          };
          var Tf = function(a, b, c, d) {
            for (var e = b.child; null !== e; ) {
              if (5 === e.tag) {
                var f = e.stateNode;
                c && d && (f = Eb(f, e.type, e.memoizedProps, e));
                Ab(a, f);
              } else if (6 === e.tag) f = e.stateNode, c && d && (f = Fb(f, e.memoizedProps, e)), Ab(a, f);
              else if (4 !== e.tag) {
                if (22 === e.tag && null !== e.memoizedState) f = e.child, null !== f && (f.return = e), Tf(a, e, true, true);
                else if (null !== e.child) {
                  e.child.return = e;
                  e = e.child;
                  continue;
                }
              }
              if (e === b) break;
              for (; null === e.sibling; ) {
                if (null === e.return || e.return === b) return;
                e = e.return;
              }
              e.sibling.return = e.return;
              e = e.sibling;
            }
          };
          Qf = function(a, b) {
            var c = b.stateNode;
            if (!Of(a, b)) {
              a = c.containerInfo;
              var d = zb(a);
              Tf(d, b, false, false);
              c.pendingChildren = d;
              Nf(b);
              Bb(a, d);
            }
          };
          Rf = function(a, b, c, d, e) {
            var f = a.stateNode, g = a.memoizedProps;
            if ((a = Of(a, b)) && g === d) b.stateNode = f;
            else {
              var h = b.stateNode, k = xe(ue.current), l = null;
              g !== d && (l = Ma(h, c, g, d, e, k));
              a && null === l ? b.stateNode = f : (f = yb(f, l, c, g, d, b, a, h), La(f, c, d, e, k) && Nf(b), b.stateNode = f, a ? Nf(b) : Pf(f, b, false, false));
            }
          };
          Sf = function(a, b, c, d) {
            c !== d ? (a = xe(we.current), c = xe(ue.current), b.stateNode = Oa(d, a, c, b), Nf(b)) : b.stateNode = a.stateNode;
          };
        } else Qf = function() {
        }, Rf = function() {
        }, Sf = function() {
        };
        function Uf(a, b) {
          if (!H) switch (a.tailMode) {
            case "hidden":
              b = a.tail;
              for (var c = null; null !== b; ) null !== b.alternate && (c = b), b = b.sibling;
              null === c ? a.tail = null : c.sibling = null;
              break;
            case "collapsed":
              c = a.tail;
              for (var d = null; null !== c; ) null !== c.alternate && (d = c), c = c.sibling;
              null === d ? b || null === a.tail ? a.tail = null : a.tail.sibling = null : d.sibling = null;
          }
        }
        function O(a) {
          var b = null !== a.alternate && a.alternate.child === a.child, c = 0, d = 0;
          if (b) for (var e = a.child; null !== e; ) c |= e.lanes | e.childLanes, d |= e.subtreeFlags & 14680064, d |= e.flags & 14680064, e.return = a, e = e.sibling;
          else for (e = a.child; null !== e; ) c |= e.lanes | e.childLanes, d |= e.subtreeFlags, d |= e.flags, e.return = a, e = e.sibling;
          a.subtreeFlags |= d;
          a.childLanes = c;
          return b;
        }
        function Vf(a, b, c) {
          var d = b.pendingProps;
          Vd(b);
          switch (b.tag) {
            case 2:
            case 16:
            case 15:
            case 0:
            case 11:
            case 7:
            case 8:
            case 12:
            case 9:
            case 14:
              return O(b), null;
            case 1:
              return A(b.type) && lc(), O(b), null;
            case 3:
              d = b.stateNode;
              ze();
              p(z);
              p(x);
              Ee();
              d.pendingContext && (d.context = d.pendingContext, d.pendingContext = null);
              if (null === a || null === a.child) fe(b) ? Nf(b) : null === a || a.memoizedState.isDehydrated && 0 === (b.flags & 256) || (b.flags |= 1024, null !== Zd && (Wf(Zd), Zd = null));
              Qf(a, b);
              O(b);
              return null;
            case 5:
              Be(b);
              c = xe(we.current);
              var e = b.type;
              if (null !== a && null != b.stateNode) Rf(a, b, e, d, c), a.ref !== b.ref && (b.flags |= 512, b.flags |= 2097152);
              else {
                if (!d) {
                  if (null === b.stateNode) throw Error(n(166));
                  O(b);
                  return null;
                }
                a = xe(ue.current);
                if (fe(b)) {
                  if (!Va) throw Error(n(175));
                  a = Qb(b.stateNode, b.type, b.memoizedProps, c, a, b, !Yd);
                  b.updateQueue = a;
                  null !== a && Nf(b);
                } else {
                  var f = Ja(e, d, c, a, b);
                  Pf(f, b, false, false);
                  b.stateNode = f;
                  La(f, e, d, c, a) && Nf(b);
                }
                null !== b.ref && (b.flags |= 512, b.flags |= 2097152);
              }
              O(b);
              return null;
            case 6:
              if (a && null != b.stateNode) Sf(a, b, a.memoizedProps, d);
              else {
                if ("string" !== typeof d && null === b.stateNode) throw Error(n(166));
                a = xe(we.current);
                c = xe(ue.current);
                if (fe(b)) {
                  if (!Va) throw Error(n(176));
                  a = b.stateNode;
                  d = b.memoizedProps;
                  if (c = Rb(a, d, b, !Yd)) {
                    if (e = Wd, null !== e) switch (e.tag) {
                      case 3:
                        Zb(e.stateNode.containerInfo, a, d, 0 !== (e.mode & 1));
                        break;
                      case 5:
                        $b(e.type, e.memoizedProps, e.stateNode, a, d, 0 !== (e.mode & 1));
                    }
                  }
                  c && Nf(b);
                } else b.stateNode = Oa(d, a, c, b);
              }
              O(b);
              return null;
            case 13:
              p(I);
              d = b.memoizedState;
              if (H && null !== Xd && 0 !== (b.mode & 1) && 0 === (b.flags & 128)) {
                for (a = Xd; a; ) a = Mb(a);
                ge();
                b.flags |= 98560;
                return b;
              }
              if (null !== d && null !== d.dehydrated) {
                d = fe(b);
                if (null === a) {
                  if (!d) throw Error(n(318));
                  if (!Va) throw Error(n(344));
                  a = b.memoizedState;
                  a = null !== a ? a.dehydrated : null;
                  if (!a) throw Error(n(317));
                  Sb(a, b);
                } else ge(), 0 === (b.flags & 128) && (b.memoizedState = null), b.flags |= 4;
                O(b);
                return null;
              }
              null !== Zd && (Wf(Zd), Zd = null);
              if (0 !== (b.flags & 128)) return b.lanes = c, b;
              d = null !== d;
              c = false;
              null === a ? fe(b) : c = null !== a.memoizedState;
              d !== c && d && (b.child.flags |= 8192, 0 !== (b.mode & 1) && (null === a || 0 !== (I.current & 1) ? 0 === P && (P = 3) : Xf()));
              null !== b.updateQueue && (b.flags |= 4);
              O(b);
              return null;
            case 4:
              return ze(), Qf(a, b), null === a && Xa(b.stateNode.containerInfo), O(b), null;
            case 10:
              return kd(b.type._context), O(b), null;
            case 17:
              return A(b.type) && lc(), O(b), null;
            case 19:
              p(I);
              e = b.memoizedState;
              if (null === e) return O(b), null;
              d = 0 !== (b.flags & 128);
              f = e.rendering;
              if (null === f) if (d) Uf(e, false);
              else {
                if (0 !== P || null !== a && 0 !== (a.flags & 128)) for (a = b.child; null !== a; ) {
                  f = Ce(a);
                  if (null !== f) {
                    b.flags |= 128;
                    Uf(e, false);
                    a = f.updateQueue;
                    null !== a && (b.updateQueue = a, b.flags |= 4);
                    b.subtreeFlags = 0;
                    a = c;
                    for (d = b.child; null !== d; ) c = d, e = a, c.flags &= 14680066, f = c.alternate, null === f ? (c.childLanes = 0, c.lanes = e, c.child = null, c.subtreeFlags = 0, c.memoizedProps = null, c.memoizedState = null, c.updateQueue = null, c.dependencies = null, c.stateNode = null) : (c.childLanes = f.childLanes, c.lanes = f.lanes, c.child = f.child, c.subtreeFlags = 0, c.deletions = null, c.memoizedProps = f.memoizedProps, c.memoizedState = f.memoizedState, c.updateQueue = f.updateQueue, c.type = f.type, e = f.dependencies, c.dependencies = null === e ? null : { lanes: e.lanes, firstContext: e.firstContext }), d = d.sibling;
                    v(I, I.current & 1 | 2);
                    return b.child;
                  }
                  a = a.sibling;
                }
                null !== e.tail && D() > Yf && (b.flags |= 128, d = true, Uf(e, false), b.lanes = 4194304);
              }
              else {
                if (!d) if (a = Ce(f), null !== a) {
                  if (b.flags |= 128, d = true, a = a.updateQueue, null !== a && (b.updateQueue = a, b.flags |= 4), Uf(e, true), null === e.tail && "hidden" === e.tailMode && !f.alternate && !H) return O(b), null;
                } else 2 * D() - e.renderingStartTime > Yf && 1073741824 !== c && (b.flags |= 128, d = true, Uf(e, false), b.lanes = 4194304);
                e.isBackwards ? (f.sibling = b.child, b.child = f) : (a = e.last, null !== a ? a.sibling = f : b.child = f, e.last = f);
              }
              if (null !== e.tail) return b = e.tail, e.rendering = b, e.tail = b.sibling, e.renderingStartTime = D(), b.sibling = null, a = I.current, v(I, d ? a & 1 | 2 : a & 1), b;
              O(b);
              return null;
            case 22:
            case 23:
              return Zf(), d = null !== b.memoizedState, null !== a && null !== a.memoizedState !== d && (b.flags |= 8192), d && 0 !== (b.mode & 1) ? 0 !== ($f & 1073741824) && (O(b), Ta && b.subtreeFlags & 6 && (b.flags |= 8192)) : O(b), null;
            case 24:
              return null;
            case 25:
              return null;
          }
          throw Error(n(156, b.tag));
        }
        var ag = da.ReactCurrentOwner, F = false;
        function Q(a, b, c, d) {
          b.child = null === a ? se(b, null, c, d) : re(b, a.child, c, d);
        }
        function bg(a, b, c, d, e) {
          c = c.render;
          var f = b.ref;
          md(b, e);
          d = Ne(a, b, c, d, f, e);
          c = Se();
          if (null !== a && !F) return b.updateQueue = a.updateQueue, b.flags &= -2053, a.lanes &= ~e, cg(a, b, e);
          H && c && Ud(b);
          b.flags |= 1;
          Q(a, b, d, e);
          return b.child;
        }
        function dg(a, b, c, d, e) {
          if (null === a) {
            var f = c.type;
            if ("function" === typeof f && !eg(f) && void 0 === f.defaultProps && null === c.compare && void 0 === c.defaultProps) return b.tag = 15, b.type = f, fg(a, b, f, d, e);
            a = oe(c.type, null, d, b, b.mode, e);
            a.ref = b.ref;
            a.return = b;
            return b.child = a;
          }
          f = a.child;
          if (0 === (a.lanes & e)) {
            var g = f.memoizedProps;
            c = c.compare;
            c = null !== c ? c : bd;
            if (c(g, d) && a.ref === b.ref) return cg(a, b, e);
          }
          b.flags |= 1;
          a = me(f, d);
          a.ref = b.ref;
          a.return = b;
          return b.child = a;
        }
        function fg(a, b, c, d, e) {
          if (null !== a) {
            var f = a.memoizedProps;
            if (bd(f, d) && a.ref === b.ref) if (F = false, b.pendingProps = d = f, 0 !== (a.lanes & e)) 0 !== (a.flags & 131072) && (F = true);
            else return b.lanes = a.lanes, cg(a, b, e);
          }
          return gg(a, b, c, d, e);
        }
        function hg(a, b, c) {
          var d = b.pendingProps, e = d.children, f = null !== a ? a.memoizedState : null;
          if ("hidden" === d.mode) if (0 === (b.mode & 1)) b.memoizedState = { baseLanes: 0, cachePool: null, transitions: null }, v(ig, $f), $f |= c;
          else if (0 !== (c & 1073741824)) b.memoizedState = { baseLanes: 0, cachePool: null, transitions: null }, d = null !== f ? f.baseLanes : c, v(ig, $f), $f |= d;
          else return a = null !== f ? f.baseLanes | c : c, b.lanes = b.childLanes = 1073741824, b.memoizedState = { baseLanes: a, cachePool: null, transitions: null }, b.updateQueue = null, v(ig, $f), $f |= a, null;
          else null !== f ? (d = f.baseLanes | c, b.memoizedState = null) : d = c, v(ig, $f), $f |= d;
          Q(a, b, e, c);
          return b.child;
        }
        function jg(a, b) {
          var c = b.ref;
          if (null === a && null !== c || null !== a && a.ref !== c) b.flags |= 512, b.flags |= 2097152;
        }
        function gg(a, b, c, d, e) {
          var f = A(c) ? jc : x.current;
          f = kc(b, f);
          md(b, e);
          c = Ne(a, b, c, d, f, e);
          d = Se();
          if (null !== a && !F) return b.updateQueue = a.updateQueue, b.flags &= -2053, a.lanes &= ~e, cg(a, b, e);
          H && d && Ud(b);
          b.flags |= 1;
          Q(a, b, c, e);
          return b.child;
        }
        function kg(a, b, c, d, e) {
          if (A(c)) {
            var f = true;
            pc(b);
          } else f = false;
          md(b, e);
          if (null === b.stateNode) null !== a && (a.alternate = null, b.alternate = null, b.flags |= 2), Gd(b, c, d), Id(b, c, d, e), d = true;
          else if (null === a) {
            var g = b.stateNode, h = b.memoizedProps;
            g.props = h;
            var k = g.context, l = c.contextType;
            "object" === typeof l && null !== l ? l = nd(l) : (l = A(c) ? jc : x.current, l = kc(b, l));
            var m = c.getDerivedStateFromProps, r = "function" === typeof m || "function" === typeof g.getSnapshotBeforeUpdate;
            r || "function" !== typeof g.UNSAFE_componentWillReceiveProps && "function" !== typeof g.componentWillReceiveProps || (h !== d || k !== l) && Hd(b, g, d, l);
            pd = false;
            var q = b.memoizedState;
            g.state = q;
            xd(b, d, g, e);
            k = b.memoizedState;
            h !== d || q !== k || z.current || pd ? ("function" === typeof m && (Bd(b, c, m, d), k = b.memoizedState), (h = pd || Fd(b, c, h, d, q, k, l)) ? (r || "function" !== typeof g.UNSAFE_componentWillMount && "function" !== typeof g.componentWillMount || ("function" === typeof g.componentWillMount && g.componentWillMount(), "function" === typeof g.UNSAFE_componentWillMount && g.UNSAFE_componentWillMount()), "function" === typeof g.componentDidMount && (b.flags |= 4194308)) : ("function" === typeof g.componentDidMount && (b.flags |= 4194308), b.memoizedProps = d, b.memoizedState = k), g.props = d, g.state = k, g.context = l, d = h) : ("function" === typeof g.componentDidMount && (b.flags |= 4194308), d = false);
          } else {
            g = b.stateNode;
            rd(a, b);
            h = b.memoizedProps;
            l = b.type === b.elementType ? h : dd(b.type, h);
            g.props = l;
            r = b.pendingProps;
            q = g.context;
            k = c.contextType;
            "object" === typeof k && null !== k ? k = nd(k) : (k = A(c) ? jc : x.current, k = kc(b, k));
            var B = c.getDerivedStateFromProps;
            (m = "function" === typeof B || "function" === typeof g.getSnapshotBeforeUpdate) || "function" !== typeof g.UNSAFE_componentWillReceiveProps && "function" !== typeof g.componentWillReceiveProps || (h !== r || q !== k) && Hd(b, g, d, k);
            pd = false;
            q = b.memoizedState;
            g.state = q;
            xd(b, d, g, e);
            var w = b.memoizedState;
            h !== r || q !== w || z.current || pd ? ("function" === typeof B && (Bd(b, c, B, d), w = b.memoizedState), (l = pd || Fd(b, c, l, d, q, w, k) || false) ? (m || "function" !== typeof g.UNSAFE_componentWillUpdate && "function" !== typeof g.componentWillUpdate || ("function" === typeof g.componentWillUpdate && g.componentWillUpdate(
              d,
              w,
              k
            ), "function" === typeof g.UNSAFE_componentWillUpdate && g.UNSAFE_componentWillUpdate(d, w, k)), "function" === typeof g.componentDidUpdate && (b.flags |= 4), "function" === typeof g.getSnapshotBeforeUpdate && (b.flags |= 1024)) : ("function" !== typeof g.componentDidUpdate || h === a.memoizedProps && q === a.memoizedState || (b.flags |= 4), "function" !== typeof g.getSnapshotBeforeUpdate || h === a.memoizedProps && q === a.memoizedState || (b.flags |= 1024), b.memoizedProps = d, b.memoizedState = w), g.props = d, g.state = w, g.context = k, d = l) : ("function" !== typeof g.componentDidUpdate || h === a.memoizedProps && q === a.memoizedState || (b.flags |= 4), "function" !== typeof g.getSnapshotBeforeUpdate || h === a.memoizedProps && q === a.memoizedState || (b.flags |= 1024), d = false);
          }
          return lg(a, b, c, d, f, e);
        }
        function lg(a, b, c, d, e, f) {
          jg(a, b);
          var g = 0 !== (b.flags & 128);
          if (!d && !g) return e && qc(b, c, false), cg(a, b, f);
          d = b.stateNode;
          ag.current = b;
          var h = g && "function" !== typeof c.getDerivedStateFromError ? null : d.render();
          b.flags |= 1;
          null !== a && g ? (b.child = re(b, a.child, null, f), b.child = re(b, null, h, f)) : Q(a, b, h, f);
          b.memoizedState = d.state;
          e && qc(b, c, true);
          return b.child;
        }
        function mg(a) {
          var b = a.stateNode;
          b.pendingContext ? mc(a, b.pendingContext, b.pendingContext !== b.context) : b.context && mc(a, b.context, false);
          ye(a, b.containerInfo);
        }
        function ng(a, b, c, d, e) {
          ge();
          he(e);
          b.flags |= 256;
          Q(a, b, c, d);
          return b.child;
        }
        var og = { dehydrated: null, treeContext: null, retryLane: 0 };
        function pg(a) {
          return { baseLanes: a, cachePool: null, transitions: null };
        }
        function qg(a, b) {
          return { baseLanes: a.baseLanes | b, cachePool: null, transitions: a.transitions };
        }
        function rg(a, b, c) {
          var d = b.pendingProps, e = I.current, f = false, g = 0 !== (b.flags & 128), h;
          (h = g) || (h = null !== a && null === a.memoizedState ? false : 0 !== (e & 2));
          if (h) f = true, b.flags &= -129;
          else if (null === a || null !== a.memoizedState) e |= 1;
          v(I, e & 1);
          if (null === a) {
            de(b);
            a = b.memoizedState;
            if (null !== a && (a = a.dehydrated, null !== a)) return 0 === (b.mode & 1) ? b.lanes = 1 : Kb(a) ? b.lanes = 8 : b.lanes = 1073741824, null;
            e = d.children;
            a = d.fallback;
            return f ? (d = b.mode, f = b.child, e = { mode: "hidden", children: e }, 0 === (d & 1) && null !== f ? (f.childLanes = 0, f.pendingProps = e) : f = sg(e, d, 0, null), a = qe(a, d, c, null), f.return = b, a.return = b, f.sibling = a, b.child = f, b.child.memoizedState = pg(c), b.memoizedState = og, a) : tg(b, e);
          }
          e = a.memoizedState;
          if (null !== e) {
            h = e.dehydrated;
            if (null !== h) {
              if (g) {
                if (b.flags & 256) return b.flags &= -257, ug(a, b, c, Error(n(422)));
                if (null !== b.memoizedState) return b.child = a.child, b.flags |= 128, null;
                f = d.fallback;
                e = b.mode;
                d = sg({ mode: "visible", children: d.children }, e, 0, null);
                f = qe(f, e, c, null);
                f.flags |= 2;
                d.return = b;
                f.return = b;
                d.sibling = f;
                b.child = d;
                0 !== (b.mode & 1) && re(
                  b,
                  a.child,
                  null,
                  c
                );
                b.child.memoizedState = pg(c);
                b.memoizedState = og;
                return f;
              }
              if (0 === (b.mode & 1)) b = ug(a, b, c, null);
              else if (Kb(h)) b = ug(a, b, c, Error(n(419)));
              else if (d = 0 !== (c & a.childLanes), F || d) {
                d = N;
                if (null !== d) {
                  switch (c & -c) {
                    case 4:
                      f = 2;
                      break;
                    case 16:
                      f = 8;
                      break;
                    case 64:
                    case 128:
                    case 256:
                    case 512:
                    case 1024:
                    case 2048:
                    case 4096:
                    case 8192:
                    case 16384:
                    case 32768:
                    case 65536:
                    case 131072:
                    case 262144:
                    case 524288:
                    case 1048576:
                    case 2097152:
                    case 4194304:
                    case 8388608:
                    case 16777216:
                    case 33554432:
                    case 67108864:
                      f = 32;
                      break;
                    case 536870912:
                      f = 268435456;
                      break;
                    default:
                      f = 0;
                  }
                  d = 0 !== (f & (d.suspendedLanes | c)) ? 0 : f;
                  0 !== d && d !== e.retryLane && (e.retryLane = d, Dd(a, d, -1));
                }
                Xf();
                b = ug(a, b, c, Error(n(421)));
              } else Jb(h) ? (b.flags |= 128, b.child = a.child, b = vg.bind(null, a), Lb(h, b), b = null) : (c = e.treeContext, Va && (Xd = Pb(h), Wd = b, H = true, Zd = null, Yd = false, null !== c && (Nd[Od++] = Qd, Nd[Od++] = Rd, Nd[Od++] = Pd, Qd = c.id, Rd = c.overflow, Pd = b)), b = tg(b, b.pendingProps.children), b.flags |= 4096);
              return b;
            }
            if (f) return d = wg(a, b, d.children, d.fallback, c), f = b.child, e = a.child.memoizedState, f.memoizedState = null === e ? pg(c) : qg(e, c), f.childLanes = a.childLanes & ~c, b.memoizedState = og, d;
            c = xg(a, b, d.children, c);
            b.memoizedState = null;
            return c;
          }
          if (f) return d = wg(a, b, d.children, d.fallback, c), f = b.child, e = a.child.memoizedState, f.memoizedState = null === e ? pg(c) : qg(e, c), f.childLanes = a.childLanes & ~c, b.memoizedState = og, d;
          c = xg(a, b, d.children, c);
          b.memoizedState = null;
          return c;
        }
        function tg(a, b) {
          b = sg({ mode: "visible", children: b }, a.mode, 0, null);
          b.return = a;
          return a.child = b;
        }
        function xg(a, b, c, d) {
          var e = a.child;
          a = e.sibling;
          c = me(e, { mode: "visible", children: c });
          0 === (b.mode & 1) && (c.lanes = d);
          c.return = b;
          c.sibling = null;
          null !== a && (d = b.deletions, null === d ? (b.deletions = [a], b.flags |= 16) : d.push(a));
          return b.child = c;
        }
        function wg(a, b, c, d, e) {
          var f = b.mode;
          a = a.child;
          var g = a.sibling, h = { mode: "hidden", children: c };
          0 === (f & 1) && b.child !== a ? (c = b.child, c.childLanes = 0, c.pendingProps = h, b.deletions = null) : (c = me(a, h), c.subtreeFlags = a.subtreeFlags & 14680064);
          null !== g ? d = me(g, d) : (d = qe(d, f, e, null), d.flags |= 2);
          d.return = b;
          c.return = b;
          c.sibling = d;
          b.child = c;
          return d;
        }
        function ug(a, b, c, d) {
          null !== d && he(d);
          re(b, a.child, null, c);
          a = tg(b, b.pendingProps.children);
          a.flags |= 2;
          b.memoizedState = null;
          return a;
        }
        function yg(a, b, c) {
          a.lanes |= b;
          var d = a.alternate;
          null !== d && (d.lanes |= b);
          ld(a.return, b, c);
        }
        function zg(a, b, c, d, e) {
          var f = a.memoizedState;
          null === f ? a.memoizedState = { isBackwards: b, rendering: null, renderingStartTime: 0, last: d, tail: c, tailMode: e } : (f.isBackwards = b, f.rendering = null, f.renderingStartTime = 0, f.last = d, f.tail = c, f.tailMode = e);
        }
        function Ag(a, b, c) {
          var d = b.pendingProps, e = d.revealOrder, f = d.tail;
          Q(a, b, d.children, c);
          d = I.current;
          if (0 !== (d & 2)) d = d & 1 | 2, b.flags |= 128;
          else {
            if (null !== a && 0 !== (a.flags & 128)) a: for (a = b.child; null !== a; ) {
              if (13 === a.tag) null !== a.memoizedState && yg(a, c, b);
              else if (19 === a.tag) yg(a, c, b);
              else if (null !== a.child) {
                a.child.return = a;
                a = a.child;
                continue;
              }
              if (a === b) break a;
              for (; null === a.sibling; ) {
                if (null === a.return || a.return === b) break a;
                a = a.return;
              }
              a.sibling.return = a.return;
              a = a.sibling;
            }
            d &= 1;
          }
          v(I, d);
          if (0 === (b.mode & 1)) b.memoizedState = null;
          else switch (e) {
            case "forwards":
              c = b.child;
              for (e = null; null !== c; ) a = c.alternate, null !== a && null === Ce(a) && (e = c), c = c.sibling;
              c = e;
              null === c ? (e = b.child, b.child = null) : (e = c.sibling, c.sibling = null);
              zg(b, false, e, c, f);
              break;
            case "backwards":
              c = null;
              e = b.child;
              for (b.child = null; null !== e; ) {
                a = e.alternate;
                if (null !== a && null === Ce(a)) {
                  b.child = e;
                  break;
                }
                a = e.sibling;
                e.sibling = c;
                c = e;
                e = a;
              }
              zg(b, true, c, null, f);
              break;
            case "together":
              zg(b, false, null, null, void 0);
              break;
            default:
              b.memoizedState = null;
          }
          return b.child;
        }
        function cg(a, b, c) {
          null !== a && (b.dependencies = a.dependencies);
          yd |= b.lanes;
          if (0 === (c & b.childLanes)) return null;
          if (null !== a && b.child !== a.child) throw Error(n(153));
          if (null !== b.child) {
            a = b.child;
            c = me(a, a.pendingProps);
            b.child = c;
            for (c.return = b; null !== a.sibling; ) a = a.sibling, c = c.sibling = me(a, a.pendingProps), c.return = b;
            c.sibling = null;
          }
          return b.child;
        }
        function Bg(a, b, c) {
          switch (b.tag) {
            case 3:
              mg(b);
              ge();
              break;
            case 5:
              Ae(b);
              break;
            case 1:
              A(b.type) && pc(b);
              break;
            case 4:
              ye(b, b.stateNode.containerInfo);
              break;
            case 10:
              jd(b, b.type._context, b.memoizedProps.value);
              break;
            case 13:
              var d = b.memoizedState;
              if (null !== d) {
                if (null !== d.dehydrated) return v(I, I.current & 1), b.flags |= 128, null;
                if (0 !== (c & b.child.childLanes)) return rg(a, b, c);
                v(I, I.current & 1);
                a = cg(a, b, c);
                return null !== a ? a.sibling : null;
              }
              v(I, I.current & 1);
              break;
            case 19:
              d = 0 !== (c & b.childLanes);
              if (0 !== (a.flags & 128)) {
                if (d) return Ag(
                  a,
                  b,
                  c
                );
                b.flags |= 128;
              }
              var e = b.memoizedState;
              null !== e && (e.rendering = null, e.tail = null, e.lastEffect = null);
              v(I, I.current);
              if (d) break;
              else return null;
            case 22:
            case 23:
              return b.lanes = 0, hg(a, b, c);
          }
          return cg(a, b, c);
        }
        function Cg(a, b) {
          Vd(b);
          switch (b.tag) {
            case 1:
              return A(b.type) && lc(), a = b.flags, a & 65536 ? (b.flags = a & -65537 | 128, b) : null;
            case 3:
              return ze(), p(z), p(x), Ee(), a = b.flags, 0 !== (a & 65536) && 0 === (a & 128) ? (b.flags = a & -65537 | 128, b) : null;
            case 5:
              return Be(b), null;
            case 13:
              p(I);
              a = b.memoizedState;
              if (null !== a && null !== a.dehydrated) {
                if (null === b.alternate) throw Error(n(340));
                ge();
              }
              a = b.flags;
              return a & 65536 ? (b.flags = a & -65537 | 128, b) : null;
            case 19:
              return p(I), null;
            case 4:
              return ze(), null;
            case 10:
              return kd(b.type._context), null;
            case 22:
            case 23:
              return Zf(), null;
            case 24:
              return null;
            default:
              return null;
          }
        }
        var Dg = false, R = false, Eg = "function" === typeof WeakSet ? WeakSet : Set, S = null;
        function Fg(a, b) {
          var c = a.ref;
          if (null !== c) if ("function" === typeof c) try {
            c(null);
          } catch (d) {
            T(a, b, d);
          }
          else c.current = null;
        }
        function Gg(a, b, c) {
          try {
            c();
          } catch (d) {
            T(a, b, d);
          }
        }
        var Hg = false;
        function Ig(a, b) {
          Ha(a.containerInfo);
          for (S = b; null !== S; ) if (a = S, b = a.child, 0 !== (a.subtreeFlags & 1028) && null !== b) b.return = a, S = b;
          else for (; null !== S; ) {
            a = S;
            try {
              var c = a.alternate;
              if (0 !== (a.flags & 1024)) switch (a.tag) {
                case 0:
                case 11:
                case 15:
                  break;
                case 1:
                  if (null !== c) {
                    var d = c.memoizedProps, e = c.memoizedState, f = a.stateNode, g = f.getSnapshotBeforeUpdate(a.elementType === a.type ? d : dd(a.type, d), e);
                    f.__reactInternalSnapshotBeforeUpdate = g;
                  }
                  break;
                case 3:
                  Ta && xb(a.stateNode.containerInfo);
                  break;
                case 5:
                case 6:
                case 4:
                case 17:
                  break;
                default:
                  throw Error(n(163));
              }
            } catch (h) {
              T(a, a.return, h);
            }
            b = a.sibling;
            if (null !== b) {
              b.return = a.return;
              S = b;
              break;
            }
            S = a.return;
          }
          c = Hg;
          Hg = false;
          return c;
        }
        function Jg(a, b, c) {
          var d = b.updateQueue;
          d = null !== d ? d.lastEffect : null;
          if (null !== d) {
            var e = d = d.next;
            do {
              if ((e.tag & a) === a) {
                var f = e.destroy;
                e.destroy = void 0;
                void 0 !== f && Gg(b, c, f);
              }
              e = e.next;
            } while (e !== d);
          }
        }
        function Kg(a, b) {
          b = b.updateQueue;
          b = null !== b ? b.lastEffect : null;
          if (null !== b) {
            var c = b = b.next;
            do {
              if ((c.tag & a) === a) {
                var d = c.create;
                c.destroy = d();
              }
              c = c.next;
            } while (c !== b);
          }
        }
        function Lg(a) {
          var b = a.ref;
          if (null !== b) {
            var c = a.stateNode;
            switch (a.tag) {
              case 5:
                a = Ea(c);
                break;
              default:
                a = c;
            }
            "function" === typeof b ? b(a) : b.current = a;
          }
        }
        function Mg(a) {
          var b = a.alternate;
          null !== b && (a.alternate = null, Mg(b));
          a.child = null;
          a.deletions = null;
          a.sibling = null;
          5 === a.tag && (b = a.stateNode, null !== b && Za(b));
          a.stateNode = null;
          a.return = null;
          a.dependencies = null;
          a.memoizedProps = null;
          a.memoizedState = null;
          a.pendingProps = null;
          a.stateNode = null;
          a.updateQueue = null;
        }
        function Ng(a) {
          return 5 === a.tag || 3 === a.tag || 4 === a.tag;
        }
        function Og(a) {
          a: for (; ; ) {
            for (; null === a.sibling; ) {
              if (null === a.return || Ng(a.return)) return null;
              a = a.return;
            }
            a.sibling.return = a.return;
            for (a = a.sibling; 5 !== a.tag && 6 !== a.tag && 18 !== a.tag; ) {
              if (a.flags & 2) continue a;
              if (null === a.child || 4 === a.tag) continue a;
              else a.child.return = a, a = a.child;
            }
            if (!(a.flags & 2)) return a.stateNode;
          }
        }
        function Pg(a, b, c) {
          var d = a.tag;
          if (5 === d || 6 === d) a = a.stateNode, b ? pb(c, a, b) : kb(c, a);
          else if (4 !== d && (a = a.child, null !== a)) for (Pg(a, b, c), a = a.sibling; null !== a; ) Pg(a, b, c), a = a.sibling;
        }
        function Qg(a, b, c) {
          var d = a.tag;
          if (5 === d || 6 === d) a = a.stateNode, b ? ob(c, a, b) : jb(c, a);
          else if (4 !== d && (a = a.child, null !== a)) for (Qg(a, b, c), a = a.sibling; null !== a; ) Qg(a, b, c), a = a.sibling;
        }
        var U = null, Rg = false;
        function Sg(a, b, c) {
          for (c = c.child; null !== c; ) Tg(a, b, c), c = c.sibling;
        }
        function Tg(a, b, c) {
          if (Rc && "function" === typeof Rc.onCommitFiberUnmount) try {
            Rc.onCommitFiberUnmount(Qc, c);
          } catch (h) {
          }
          switch (c.tag) {
            case 5:
              R || Fg(c, b);
            case 6:
              if (Ta) {
                var d = U, e = Rg;
                U = null;
                Sg(a, b, c);
                U = d;
                Rg = e;
                null !== U && (Rg ? rb(U, c.stateNode) : qb(U, c.stateNode));
              } else Sg(a, b, c);
              break;
            case 18:
              Ta && null !== U && (Rg ? Xb(U, c.stateNode) : Wb(U, c.stateNode));
              break;
            case 4:
              Ta ? (d = U, e = Rg, U = c.stateNode.containerInfo, Rg = true, Sg(a, b, c), U = d, Rg = e) : (Ua && (d = c.stateNode.containerInfo, e = zb(d), Cb(d, e)), Sg(a, b, c));
              break;
            case 0:
            case 11:
            case 14:
            case 15:
              if (!R && (d = c.updateQueue, null !== d && (d = d.lastEffect, null !== d))) {
                e = d = d.next;
                do {
                  var f = e, g = f.destroy;
                  f = f.tag;
                  void 0 !== g && (0 !== (f & 2) ? Gg(c, b, g) : 0 !== (f & 4) && Gg(c, b, g));
                  e = e.next;
                } while (e !== d);
              }
              Sg(a, b, c);
              break;
            case 1:
              if (!R && (Fg(c, b), d = c.stateNode, "function" === typeof d.componentWillUnmount)) try {
                d.props = c.memoizedProps, d.state = c.memoizedState, d.componentWillUnmount();
              } catch (h) {
                T(c, b, h);
              }
              Sg(a, b, c);
              break;
            case 21:
              Sg(a, b, c);
              break;
            case 22:
              c.mode & 1 ? (R = (d = R) || null !== c.memoizedState, Sg(a, b, c), R = d) : Sg(a, b, c);
              break;
            default:
              Sg(
                a,
                b,
                c
              );
          }
        }
        function Ug(a) {
          var b = a.updateQueue;
          if (null !== b) {
            a.updateQueue = null;
            var c = a.stateNode;
            null === c && (c = a.stateNode = new Eg());
            b.forEach(function(b2) {
              var d = Vg.bind(null, a, b2);
              c.has(b2) || (c.add(b2), b2.then(d, d));
            });
          }
        }
        function Wg(a, b) {
          var c = b.deletions;
          if (null !== c) for (var d = 0; d < c.length; d++) {
            var e = c[d];
            try {
              var f = a, g = b;
              if (Ta) {
                var h = g;
                a: for (; null !== h; ) {
                  switch (h.tag) {
                    case 5:
                      U = h.stateNode;
                      Rg = false;
                      break a;
                    case 3:
                      U = h.stateNode.containerInfo;
                      Rg = true;
                      break a;
                    case 4:
                      U = h.stateNode.containerInfo;
                      Rg = true;
                      break a;
                  }
                  h = h.return;
                }
                if (null === U) throw Error(n(160));
                Tg(f, g, e);
                U = null;
                Rg = false;
              } else Tg(f, g, e);
              var k = e.alternate;
              null !== k && (k.return = null);
              e.return = null;
            } catch (l) {
              T(e, b, l);
            }
          }
          if (b.subtreeFlags & 12854) for (b = b.child; null !== b; ) Xg(b, a), b = b.sibling;
        }
        function Xg(a, b) {
          var c = a.alternate, d = a.flags;
          switch (a.tag) {
            case 0:
            case 11:
            case 14:
            case 15:
              Wg(b, a);
              Yg(a);
              if (d & 4) {
                try {
                  Jg(3, a, a.return), Kg(3, a);
                } catch (k) {
                  T(a, a.return, k);
                }
                try {
                  Jg(5, a, a.return);
                } catch (k) {
                  T(a, a.return, k);
                }
              }
              break;
            case 1:
              Wg(b, a);
              Yg(a);
              d & 512 && null !== c && Fg(c, c.return);
              break;
            case 5:
              Wg(b, a);
              Yg(a);
              d & 512 && null !== c && Fg(c, c.return);
              if (Ta) {
                if (a.flags & 32) {
                  var e = a.stateNode;
                  try {
                    sb(e);
                  } catch (k) {
                    T(a, a.return, k);
                  }
                }
                if (d & 4 && (e = a.stateNode, null != e)) {
                  var f = a.memoizedProps;
                  c = null !== c ? c.memoizedProps : f;
                  d = a.type;
                  b = a.updateQueue;
                  a.updateQueue = null;
                  if (null !== b) try {
                    nb(e, b, d, c, f, a);
                  } catch (k) {
                    T(a, a.return, k);
                  }
                }
              }
              break;
            case 6:
              Wg(b, a);
              Yg(a);
              if (d & 4 && Ta) {
                if (null === a.stateNode) throw Error(n(162));
                e = a.stateNode;
                f = a.memoizedProps;
                c = null !== c ? c.memoizedProps : f;
                try {
                  lb(e, c, f);
                } catch (k) {
                  T(a, a.return, k);
                }
              }
              break;
            case 3:
              Wg(b, a);
              Yg(a);
              if (d & 4) {
                if (Ta && Va && null !== c && c.memoizedState.isDehydrated) try {
                  Ub(b.containerInfo);
                } catch (k) {
                  T(a, a.return, k);
                }
                if (Ua) {
                  c = b.containerInfo;
                  e = b.pendingChildren;
                  try {
                    Cb(c, e);
                  } catch (k) {
                    T(a, a.return, k);
                  }
                }
              }
              break;
            case 4:
              Wg(
                b,
                a
              );
              Yg(a);
              if (d & 4 && Ua) {
                e = a.stateNode;
                c = e.containerInfo;
                e = e.pendingChildren;
                try {
                  Cb(c, e);
                } catch (k) {
                  T(a, a.return, k);
                }
              }
              break;
            case 13:
              Wg(b, a);
              Yg(a);
              c = a.child;
              c.flags & 8192 && null !== c.memoizedState && (null === c.alternate || null === c.alternate.memoizedState) && (Zg = D());
              d & 4 && Ug(a);
              break;
            case 22:
              c = null !== c && null !== c.memoizedState;
              if (a.mode & 1) {
                var g = R;
                R = g || c;
                Wg(b, a);
                R = g;
              } else Wg(b, a);
              Yg(a);
              if (d & 8192) {
                d = null !== a.memoizedState;
                if (Ta) {
                  a: if (b = null, Ta) for (g = a; ; ) {
                    if (5 === g.tag) {
                      if (null === b) {
                        b = g;
                        try {
                          e = g.stateNode, d ? tb(e) : vb(
                            g.stateNode,
                            g.memoizedProps
                          );
                        } catch (k) {
                          T(a, a.return, k);
                        }
                      }
                    } else if (6 === g.tag) {
                      if (null === b) try {
                        f = g.stateNode, d ? ub(f) : wb(f, g.memoizedProps);
                      } catch (k) {
                        T(a, a.return, k);
                      }
                    } else if ((22 !== g.tag && 23 !== g.tag || null === g.memoizedState || g === a) && null !== g.child) {
                      g.child.return = g;
                      g = g.child;
                      continue;
                    }
                    if (g === a) break a;
                    for (; null === g.sibling; ) {
                      if (null === g.return || g.return === a) break a;
                      b === g && (b = null);
                      g = g.return;
                    }
                    b === g && (b = null);
                    g.sibling.return = g.return;
                    g = g.sibling;
                  }
                }
                if (d && !c && 0 !== (a.mode & 1)) for (S = a, a = a.child; null !== a; ) {
                  for (c = S = a; null !== S; ) {
                    e = S;
                    f = e.child;
                    switch (e.tag) {
                      case 0:
                      case 11:
                      case 14:
                      case 15:
                        Jg(4, e, e.return);
                        break;
                      case 1:
                        Fg(e, e.return);
                        var h = e.stateNode;
                        if ("function" === typeof h.componentWillUnmount) {
                          d = e;
                          b = e.return;
                          try {
                            g = d, h.props = g.memoizedProps, h.state = g.memoizedState, h.componentWillUnmount();
                          } catch (k) {
                            T(d, b, k);
                          }
                        }
                        break;
                      case 5:
                        Fg(e, e.return);
                        break;
                      case 22:
                        if (null !== e.memoizedState) {
                          $g(c);
                          continue;
                        }
                    }
                    null !== f ? (f.return = e, S = f) : $g(c);
                  }
                  a = a.sibling;
                }
              }
              break;
            case 19:
              Wg(b, a);
              Yg(a);
              d & 4 && Ug(a);
              break;
            case 21:
              break;
            default:
              Wg(b, a), Yg(a);
          }
        }
        function Yg(a) {
          var b = a.flags;
          if (b & 2) {
            try {
              if (Ta) {
                b: {
                  for (var c = a.return; null !== c; ) {
                    if (Ng(c)) {
                      var d = c;
                      break b;
                    }
                    c = c.return;
                  }
                  throw Error(n(160));
                }
                switch (d.tag) {
                  case 5:
                    var e = d.stateNode;
                    d.flags & 32 && (sb(e), d.flags &= -33);
                    var f = Og(a);
                    Qg(a, f, e);
                    break;
                  case 3:
                  case 4:
                    var g = d.stateNode.containerInfo, h = Og(a);
                    Pg(a, h, g);
                    break;
                  default:
                    throw Error(n(161));
                }
              }
            } catch (k) {
              T(a, a.return, k);
            }
            a.flags &= -3;
          }
          b & 4096 && (a.flags &= -4097);
        }
        function ah(a, b, c) {
          S = a;
          bh(a, b, c);
        }
        function bh(a, b, c) {
          for (var d = 0 !== (a.mode & 1); null !== S; ) {
            var e = S, f = e.child;
            if (22 === e.tag && d) {
              var g = null !== e.memoizedState || Dg;
              if (!g) {
                var h = e.alternate, k = null !== h && null !== h.memoizedState || R;
                h = Dg;
                var l = R;
                Dg = g;
                if ((R = k) && !l) for (S = e; null !== S; ) g = S, k = g.child, 22 === g.tag && null !== g.memoizedState ? ch(e) : null !== k ? (k.return = g, S = k) : ch(e);
                for (; null !== f; ) S = f, bh(f, b, c), f = f.sibling;
                S = e;
                Dg = h;
                R = l;
              }
              dh(a, b, c);
            } else 0 !== (e.subtreeFlags & 8772) && null !== f ? (f.return = e, S = f) : dh(a, b, c);
          }
        }
        function dh(a) {
          for (; null !== S; ) {
            var b = S;
            if (0 !== (b.flags & 8772)) {
              var c = b.alternate;
              try {
                if (0 !== (b.flags & 8772)) switch (b.tag) {
                  case 0:
                  case 11:
                  case 15:
                    R || Kg(5, b);
                    break;
                  case 1:
                    var d = b.stateNode;
                    if (b.flags & 4 && !R) if (null === c) d.componentDidMount();
                    else {
                      var e = b.elementType === b.type ? c.memoizedProps : dd(b.type, c.memoizedProps);
                      d.componentDidUpdate(e, c.memoizedState, d.__reactInternalSnapshotBeforeUpdate);
                    }
                    var f = b.updateQueue;
                    null !== f && zd(b, f, d);
                    break;
                  case 3:
                    var g = b.updateQueue;
                    if (null !== g) {
                      c = null;
                      if (null !== b.child) switch (b.child.tag) {
                        case 5:
                          c = Ea(b.child.stateNode);
                          break;
                        case 1:
                          c = b.child.stateNode;
                      }
                      zd(b, g, c);
                    }
                    break;
                  case 5:
                    var h = b.stateNode;
                    null === c && b.flags & 4 && mb(h, b.type, b.memoizedProps, b);
                    break;
                  case 6:
                    break;
                  case 4:
                    break;
                  case 12:
                    break;
                  case 13:
                    if (Va && null === b.memoizedState) {
                      var k = b.alternate;
                      if (null !== k) {
                        var l = k.memoizedState;
                        if (null !== l) {
                          var m = l.dehydrated;
                          null !== m && Vb(m);
                        }
                      }
                    }
                    break;
                  case 19:
                  case 17:
                  case 21:
                  case 22:
                  case 23:
                    break;
                  default:
                    throw Error(n(163));
                }
                R || b.flags & 512 && Lg(b);
              } catch (r) {
                T(b, b.return, r);
              }
            }
            if (b === a) {
              S = null;
              break;
            }
            c = b.sibling;
            if (null !== c) {
              c.return = b.return;
              S = c;
              break;
            }
            S = b.return;
          }
        }
        function $g(a) {
          for (; null !== S; ) {
            var b = S;
            if (b === a) {
              S = null;
              break;
            }
            var c = b.sibling;
            if (null !== c) {
              c.return = b.return;
              S = c;
              break;
            }
            S = b.return;
          }
        }
        function ch(a) {
          for (; null !== S; ) {
            var b = S;
            try {
              switch (b.tag) {
                case 0:
                case 11:
                case 15:
                  var c = b.return;
                  try {
                    Kg(4, b);
                  } catch (k) {
                    T(b, c, k);
                  }
                  break;
                case 1:
                  var d = b.stateNode;
                  if ("function" === typeof d.componentDidMount) {
                    var e = b.return;
                    try {
                      d.componentDidMount();
                    } catch (k) {
                      T(b, e, k);
                    }
                  }
                  var f = b.return;
                  try {
                    Lg(b);
                  } catch (k) {
                    T(b, f, k);
                  }
                  break;
                case 5:
                  var g = b.return;
                  try {
                    Lg(b);
                  } catch (k) {
                    T(b, g, k);
                  }
              }
            } catch (k) {
              T(b, b.return, k);
            }
            if (b === a) {
              S = null;
              break;
            }
            var h = b.sibling;
            if (null !== h) {
              h.return = b.return;
              S = h;
              break;
            }
            S = b.return;
          }
        }
        var eh = 0, fh = 1, gh = 2, hh = 3, ih = 4;
        if ("function" === typeof Symbol && Symbol.for) {
          var jh = Symbol.for;
          eh = jh("selector.component");
          fh = jh("selector.has_pseudo_class");
          gh = jh("selector.role");
          hh = jh("selector.test_id");
          ih = jh("selector.text");
        }
        function kh(a) {
          var b = Wa(a);
          if (null != b) {
            if ("string" !== typeof b.memoizedProps["data-testname"]) throw Error(n(364));
            return b;
          }
          a = cb(a);
          if (null === a) throw Error(n(362));
          return a.stateNode.current;
        }
        function lh(a, b) {
          switch (b.$$typeof) {
            case eh:
              if (a.type === b.value) return true;
              break;
            case fh:
              a: {
                b = b.value;
                a = [a, 0];
                for (var c = 0; c < a.length; ) {
                  var d = a[c++], e = a[c++], f = b[e];
                  if (5 !== d.tag || !fb(d)) {
                    for (; null != f && lh(d, f); ) e++, f = b[e];
                    if (e === b.length) {
                      b = true;
                      break a;
                    } else for (d = d.child; null !== d; ) a.push(d, e), d = d.sibling;
                  }
                }
                b = false;
              }
              return b;
            case gh:
              if (5 === a.tag && gb(a.stateNode, b.value)) return true;
              break;
            case ih:
              if (5 === a.tag || 6 === a.tag) {
                if (a = eb(a), null !== a && 0 <= a.indexOf(b.value)) return true;
              }
              break;
            case hh:
              if (5 === a.tag && (a = a.memoizedProps["data-testname"], "string" === typeof a && a.toLowerCase() === b.value.toLowerCase())) return true;
              break;
            default:
              throw Error(n(365));
          }
          return false;
        }
        function mh(a) {
          switch (a.$$typeof) {
            case eh:
              return "<" + (ua(a.value) || "Unknown") + ">";
            case fh:
              return ":has(" + (mh(a) || "") + ")";
            case gh:
              return '[role="' + a.value + '"]';
            case ih:
              return '"' + a.value + '"';
            case hh:
              return '[data-testname="' + a.value + '"]';
            default:
              throw Error(n(365));
          }
        }
        function nh(a, b) {
          var c = [];
          a = [a, 0];
          for (var d = 0; d < a.length; ) {
            var e = a[d++], f = a[d++], g = b[f];
            if (5 !== e.tag || !fb(e)) {
              for (; null != g && lh(e, g); ) f++, g = b[f];
              if (f === b.length) c.push(e);
              else for (e = e.child; null !== e; ) a.push(e, f), e = e.sibling;
            }
          }
          return c;
        }
        function oh(a, b) {
          if (!bb) throw Error(n(363));
          a = kh(a);
          a = nh(a, b);
          b = [];
          a = Array.from(a);
          for (var c = 0; c < a.length; ) {
            var d = a[c++];
            if (5 === d.tag) fb(d) || b.push(d.stateNode);
            else for (d = d.child; null !== d; ) a.push(d), d = d.sibling;
          }
          return b;
        }
        var ph = Math.ceil, qh = da.ReactCurrentDispatcher, rh = da.ReactCurrentOwner, V = da.ReactCurrentBatchConfig, W = 0, N = null, X = null, Y = 0, $f = 0, ig = hc(0), P = 0, sh = null, yd = 0, th = 0, uh = 0, vh = null, wh = null, Zg = 0, Yf = Infinity, xh = null;
        function yh() {
          Yf = D() + 500;
        }
        var Ff = false, Gf = null, If = null, zh = false, Ah = null, Bh = 0, Ch = 0, Dh = null, Eh = -1, Fh = 0;
        function G() {
          return 0 !== (W & 6) ? D() : -1 !== Eh ? Eh : Eh = D();
        }
        function Cd(a) {
          if (0 === (a.mode & 1)) return 1;
          if (0 !== (W & 2) && 0 !== Y) return Y & -Y;
          if (null !== ad.transition) return 0 === Fh && (Fh = Cc()), Fh;
          a = C;
          return 0 !== a ? a : Ya();
        }
        function Dd(a, b, c) {
          if (50 < Ch) throw Ch = 0, Dh = null, Error(n(185));
          var d = Gh(a, b);
          if (null === d) return null;
          Ec(d, b, c);
          if (0 === (W & 2) || d !== N) d === N && (0 === (W & 2) && (th |= b), 4 === P && Hh(d, Y)), Ih(d, c), 1 === b && 0 === W && 0 === (a.mode & 1) && (yh(), Wc && $c());
          return d;
        }
        function Gh(a, b) {
          a.lanes |= b;
          var c = a.alternate;
          null !== c && (c.lanes |= b);
          c = a;
          for (a = a.return; null !== a; ) a.childLanes |= b, c = a.alternate, null !== c && (c.childLanes |= b), c = a, a = a.return;
          return 3 === c.tag ? c.stateNode : null;
        }
        function ud(a) {
          return (null !== N || null !== od) && 0 !== (a.mode & 1) && 0 === (W & 2);
        }
        function Ih(a, b) {
          var c = a.callbackNode;
          Ac(a, b);
          var d = yc(a, a === N ? Y : 0);
          if (0 === d) null !== c && Jc(c), a.callbackNode = null, a.callbackPriority = 0;
          else if (b = d & -d, a.callbackPriority !== b) {
            null != c && Jc(c);
            if (1 === b) 0 === a.tag ? Zc(Jh.bind(null, a)) : Yc(Jh.bind(null, a)), $a ? ab(function() {
              0 === W && $c();
            }) : Ic(Mc, $c), c = null;
            else {
              switch (Hc(d)) {
                case 1:
                  c = Mc;
                  break;
                case 4:
                  c = Nc;
                  break;
                case 16:
                  c = Oc;
                  break;
                case 536870912:
                  c = Pc;
                  break;
                default:
                  c = Oc;
              }
              c = Kh(c, Lh.bind(null, a));
            }
            a.callbackPriority = b;
            a.callbackNode = c;
          }
        }
        function Lh(a, b) {
          Eh = -1;
          Fh = 0;
          if (0 !== (W & 6)) throw Error(n(327));
          var c = a.callbackNode;
          if (Mh() && a.callbackNode !== c) return null;
          var d = yc(a, a === N ? Y : 0);
          if (0 === d) return null;
          if (0 !== (d & 30) || 0 !== (d & a.expiredLanes) || b) b = Nh(a, d);
          else {
            b = d;
            var e = W;
            W |= 2;
            var f = Oh();
            if (N !== a || Y !== b) xh = null, yh(), Ph(a, b);
            do
              try {
                Qh();
                break;
              } catch (h) {
                Rh(a, h);
              }
            while (1);
            id();
            qh.current = f;
            W = e;
            null !== X ? b = 0 : (N = null, Y = 0, b = P);
          }
          if (0 !== b) {
            2 === b && (e = Bc(a), 0 !== e && (d = e, b = Sh(a, e)));
            if (1 === b) throw c = sh, Ph(a, 0), Hh(a, d), Ih(a, D()), c;
            if (6 === b) Hh(a, d);
            else {
              e = a.current.alternate;
              if (0 === (d & 30) && !Th(e) && (b = Nh(a, d), 2 === b && (f = Bc(a), 0 !== f && (d = f, b = Sh(a, f))), 1 === b)) throw c = sh, Ph(a, 0), Hh(a, d), Ih(a, D()), c;
              a.finishedWork = e;
              a.finishedLanes = d;
              switch (b) {
                case 0:
                case 1:
                  throw Error(n(345));
                case 2:
                  Uh(a, wh, xh);
                  break;
                case 3:
                  Hh(a, d);
                  if ((d & 130023424) === d && (b = Zg + 500 - D(), 10 < b)) {
                    if (0 !== yc(a, 0)) break;
                    e = a.suspendedLanes;
                    if ((e & d) !== d) {
                      G();
                      a.pingedLanes |= a.suspendedLanes & e;
                      break;
                    }
                    a.timeoutHandle = Pa(Uh.bind(null, a, wh, xh), b);
                    break;
                  }
                  Uh(a, wh, xh);
                  break;
                case 4:
                  Hh(a, d);
                  if ((d & 4194240) === d) break;
                  b = a.eventTimes;
                  for (e = -1; 0 < d; ) {
                    var g = 31 - sc(d);
                    f = 1 << g;
                    g = b[g];
                    g > e && (e = g);
                    d &= ~f;
                  }
                  d = e;
                  d = D() - d;
                  d = (120 > d ? 120 : 480 > d ? 480 : 1080 > d ? 1080 : 1920 > d ? 1920 : 3e3 > d ? 3e3 : 4320 > d ? 4320 : 1960 * ph(d / 1960)) - d;
                  if (10 < d) {
                    a.timeoutHandle = Pa(Uh.bind(null, a, wh, xh), d);
                    break;
                  }
                  Uh(a, wh, xh);
                  break;
                case 5:
                  Uh(a, wh, xh);
                  break;
                default:
                  throw Error(n(329));
              }
            }
          }
          Ih(a, D());
          return a.callbackNode === c ? Lh.bind(null, a) : null;
        }
        function Sh(a, b) {
          var c = vh;
          a.current.memoizedState.isDehydrated && (Ph(a, b).flags |= 256);
          a = Nh(a, b);
          2 !== a && (b = wh, wh = c, null !== b && Wf(b));
          return a;
        }
        function Wf(a) {
          null === wh ? wh = a : wh.push.apply(wh, a);
        }
        function Th(a) {
          for (var b = a; ; ) {
            if (b.flags & 16384) {
              var c = b.updateQueue;
              if (null !== c && (c = c.stores, null !== c)) for (var d = 0; d < c.length; d++) {
                var e = c[d], f = e.getSnapshot;
                e = e.value;
                try {
                  if (!Uc(f(), e)) return false;
                } catch (g) {
                  return false;
                }
              }
            }
            c = b.child;
            if (b.subtreeFlags & 16384 && null !== c) c.return = b, b = c;
            else {
              if (b === a) break;
              for (; null === b.sibling; ) {
                if (null === b.return || b.return === a) return true;
                b = b.return;
              }
              b.sibling.return = b.return;
              b = b.sibling;
            }
          }
          return true;
        }
        function Hh(a, b) {
          b &= ~uh;
          b &= ~th;
          a.suspendedLanes |= b;
          a.pingedLanes &= ~b;
          for (a = a.expirationTimes; 0 < b; ) {
            var c = 31 - sc(b), d = 1 << c;
            a[c] = -1;
            b &= ~d;
          }
        }
        function Jh(a) {
          if (0 !== (W & 6)) throw Error(n(327));
          Mh();
          var b = yc(a, 0);
          if (0 === (b & 1)) return Ih(a, D()), null;
          var c = Nh(a, b);
          if (0 !== a.tag && 2 === c) {
            var d = Bc(a);
            0 !== d && (b = d, c = Sh(a, d));
          }
          if (1 === c) throw c = sh, Ph(a, 0), Hh(a, b), Ih(a, D()), c;
          if (6 === c) throw Error(n(345));
          a.finishedWork = a.current.alternate;
          a.finishedLanes = b;
          Uh(a, wh, xh);
          Ih(a, D());
          return null;
        }
        function Vh(a) {
          null !== Ah && 0 === Ah.tag && 0 === (W & 6) && Mh();
          var b = W;
          W |= 1;
          var c = V.transition, d = C;
          try {
            if (V.transition = null, C = 1, a) return a();
          } finally {
            C = d, V.transition = c, W = b, 0 === (W & 6) && $c();
          }
        }
        function Zf() {
          $f = ig.current;
          p(ig);
        }
        function Ph(a, b) {
          a.finishedWork = null;
          a.finishedLanes = 0;
          var c = a.timeoutHandle;
          c !== Ra && (a.timeoutHandle = Ra, Qa(c));
          if (null !== X) for (c = X.return; null !== c; ) {
            var d = c;
            Vd(d);
            switch (d.tag) {
              case 1:
                d = d.type.childContextTypes;
                null !== d && void 0 !== d && lc();
                break;
              case 3:
                ze();
                p(z);
                p(x);
                Ee();
                break;
              case 5:
                Be(d);
                break;
              case 4:
                ze();
                break;
              case 13:
                p(I);
                break;
              case 19:
                p(I);
                break;
              case 10:
                kd(d.type._context);
                break;
              case 22:
              case 23:
                Zf();
            }
            c = c.return;
          }
          N = a;
          X = a = me(a.current, null);
          Y = $f = b;
          P = 0;
          sh = null;
          uh = th = yd = 0;
          wh = vh = null;
          if (null !== od) {
            for (b = 0; b < od.length; b++) if (c = od[b], d = c.interleaved, null !== d) {
              c.interleaved = null;
              var e = d.next, f = c.pending;
              if (null !== f) {
                var g = f.next;
                f.next = e;
                d.next = g;
              }
              c.pending = d;
            }
            od = null;
          }
          return a;
        }
        function Rh(a, b) {
          do {
            var c = X;
            try {
              id();
              Fe.current = Re;
              if (Ie) {
                for (var d = J.memoizedState; null !== d; ) {
                  var e = d.queue;
                  null !== e && (e.pending = null);
                  d = d.next;
                }
                Ie = false;
              }
              He = 0;
              L = K = J = null;
              Je = false;
              Ke = 0;
              rh.current = null;
              if (null === c || null === c.return) {
                P = 1;
                sh = b;
                X = null;
                break;
              }
              a: {
                var f = a, g = c.return, h = c, k = b;
                b = Y;
                h.flags |= 32768;
                if (null !== k && "object" === typeof k && "function" === typeof k.then) {
                  var l = k, m = h, r = m.tag;
                  if (0 === (m.mode & 1) && (0 === r || 11 === r || 15 === r)) {
                    var q = m.alternate;
                    q ? (m.updateQueue = q.updateQueue, m.memoizedState = q.memoizedState, m.lanes = q.lanes) : (m.updateQueue = null, m.memoizedState = null);
                  }
                  var B = Lf(g);
                  if (null !== B) {
                    B.flags &= -257;
                    Mf(B, g, h, f, b);
                    B.mode & 1 && Jf(f, l, b);
                    b = B;
                    k = l;
                    var w = b.updateQueue;
                    if (null === w) {
                      var Z = /* @__PURE__ */ new Set();
                      Z.add(k);
                      b.updateQueue = Z;
                    } else w.add(k);
                    break a;
                  } else {
                    if (0 === (b & 1)) {
                      Jf(f, l, b);
                      Xf();
                      break a;
                    }
                    k = Error(n(426));
                  }
                } else if (H && h.mode & 1) {
                  var za = Lf(g);
                  if (null !== za) {
                    0 === (za.flags & 65536) && (za.flags |= 256);
                    Mf(za, g, h, f, b);
                    he(k);
                    break a;
                  }
                }
                f = k;
                4 !== P && (P = 2);
                null === vh ? vh = [f] : vh.push(f);
                k = Bf(k, h);
                h = g;
                do {
                  switch (h.tag) {
                    case 3:
                      h.flags |= 65536;
                      b &= -b;
                      h.lanes |= b;
                      var E = Ef(h, k, b);
                      wd(h, E);
                      break a;
                    case 1:
                      f = k;
                      var u = h.type, t = h.stateNode;
                      if (0 === (h.flags & 128) && ("function" === typeof u.getDerivedStateFromError || null !== t && "function" === typeof t.componentDidCatch && (null === If || !If.has(t)))) {
                        h.flags |= 65536;
                        b &= -b;
                        h.lanes |= b;
                        var Db = Hf(h, f, b);
                        wd(h, Db);
                        break a;
                      }
                  }
                  h = h.return;
                } while (null !== h);
              }
              Wh(c);
            } catch (oc) {
              b = oc;
              X === c && null !== c && (X = c = c.return);
              continue;
            }
            break;
          } while (1);
        }
        function Oh() {
          var a = qh.current;
          qh.current = Re;
          return null === a ? Re : a;
        }
        function Xf() {
          if (0 === P || 3 === P || 2 === P) P = 4;
          null === N || 0 === (yd & 268435455) && 0 === (th & 268435455) || Hh(N, Y);
        }
        function Nh(a, b) {
          var c = W;
          W |= 2;
          var d = Oh();
          if (N !== a || Y !== b) xh = null, Ph(a, b);
          do
            try {
              Xh();
              break;
            } catch (e) {
              Rh(a, e);
            }
          while (1);
          id();
          W = c;
          qh.current = d;
          if (null !== X) throw Error(n(261));
          N = null;
          Y = 0;
          return P;
        }
        function Xh() {
          for (; null !== X; ) Yh(X);
        }
        function Qh() {
          for (; null !== X && !Kc(); ) Yh(X);
        }
        function Yh(a) {
          var b = Zh(a.alternate, a, $f);
          a.memoizedProps = a.pendingProps;
          null === b ? Wh(a) : X = b;
          rh.current = null;
        }
        function Wh(a) {
          var b = a;
          do {
            var c = b.alternate;
            a = b.return;
            if (0 === (b.flags & 32768)) {
              if (c = Vf(c, b, $f), null !== c) {
                X = c;
                return;
              }
            } else {
              c = Cg(c, b);
              if (null !== c) {
                c.flags &= 32767;
                X = c;
                return;
              }
              if (null !== a) a.flags |= 32768, a.subtreeFlags = 0, a.deletions = null;
              else {
                P = 6;
                X = null;
                return;
              }
            }
            b = b.sibling;
            if (null !== b) {
              X = b;
              return;
            }
            X = b = a;
          } while (null !== b);
          0 === P && (P = 5);
        }
        function Uh(a, b, c) {
          var d = C, e = V.transition;
          try {
            V.transition = null, C = 1, $h(a, b, c, d);
          } finally {
            V.transition = e, C = d;
          }
          return null;
        }
        function $h(a, b, c, d) {
          do
            Mh();
          while (null !== Ah);
          if (0 !== (W & 6)) throw Error(n(327));
          c = a.finishedWork;
          var e = a.finishedLanes;
          if (null === c) return null;
          a.finishedWork = null;
          a.finishedLanes = 0;
          if (c === a.current) throw Error(n(177));
          a.callbackNode = null;
          a.callbackPriority = 0;
          var f = c.lanes | c.childLanes;
          Fc(a, f);
          a === N && (X = N = null, Y = 0);
          0 === (c.subtreeFlags & 2064) && 0 === (c.flags & 2064) || zh || (zh = true, Kh(Oc, function() {
            Mh();
            return null;
          }));
          f = 0 !== (c.flags & 15990);
          if (0 !== (c.subtreeFlags & 15990) || f) {
            f = V.transition;
            V.transition = null;
            var g = C;
            C = 1;
            var h = W;
            W |= 4;
            rh.current = null;
            Ig(a, c);
            Xg(c, a);
            Ia(a.containerInfo);
            a.current = c;
            ah(c, a, e);
            Lc();
            W = h;
            C = g;
            V.transition = f;
          } else a.current = c;
          zh && (zh = false, Ah = a, Bh = e);
          f = a.pendingLanes;
          0 === f && (If = null);
          Sc(c.stateNode, d);
          Ih(a, D());
          if (null !== b) for (d = a.onRecoverableError, c = 0; c < b.length; c++) d(b[c]);
          if (Ff) throw Ff = false, a = Gf, Gf = null, a;
          0 !== (Bh & 1) && 0 !== a.tag && Mh();
          f = a.pendingLanes;
          0 !== (f & 1) ? a === Dh ? Ch++ : (Ch = 0, Dh = a) : Ch = 0;
          $c();
          return null;
        }
        function Mh() {
          if (null !== Ah) {
            var a = Hc(Bh), b = V.transition, c = C;
            try {
              V.transition = null;
              C = 16 > a ? 16 : a;
              if (null === Ah) var d = false;
              else {
                a = Ah;
                Ah = null;
                Bh = 0;
                if (0 !== (W & 6)) throw Error(n(331));
                var e = W;
                W |= 4;
                for (S = a.current; null !== S; ) {
                  var f = S, g = f.child;
                  if (0 !== (S.flags & 16)) {
                    var h = f.deletions;
                    if (null !== h) {
                      for (var k = 0; k < h.length; k++) {
                        var l = h[k];
                        for (S = l; null !== S; ) {
                          var m = S;
                          switch (m.tag) {
                            case 0:
                            case 11:
                            case 15:
                              Jg(8, m, f);
                          }
                          var r = m.child;
                          if (null !== r) r.return = m, S = r;
                          else for (; null !== S; ) {
                            m = S;
                            var q = m.sibling, B = m.return;
                            Mg(m);
                            if (m === l) {
                              S = null;
                              break;
                            }
                            if (null !== q) {
                              q.return = B;
                              S = q;
                              break;
                            }
                            S = B;
                          }
                        }
                      }
                      var w = f.alternate;
                      if (null !== w) {
                        var Z = w.child;
                        if (null !== Z) {
                          w.child = null;
                          do {
                            var za = Z.sibling;
                            Z.sibling = null;
                            Z = za;
                          } while (null !== Z);
                        }
                      }
                      S = f;
                    }
                  }
                  if (0 !== (f.subtreeFlags & 2064) && null !== g) g.return = f, S = g;
                  else b: for (; null !== S; ) {
                    f = S;
                    if (0 !== (f.flags & 2048)) switch (f.tag) {
                      case 0:
                      case 11:
                      case 15:
                        Jg(9, f, f.return);
                    }
                    var E = f.sibling;
                    if (null !== E) {
                      E.return = f.return;
                      S = E;
                      break b;
                    }
                    S = f.return;
                  }
                }
                var u = a.current;
                for (S = u; null !== S; ) {
                  g = S;
                  var t = g.child;
                  if (0 !== (g.subtreeFlags & 2064) && null !== t) t.return = g, S = t;
                  else b: for (g = u; null !== S; ) {
                    h = S;
                    if (0 !== (h.flags & 2048)) try {
                      switch (h.tag) {
                        case 0:
                        case 11:
                        case 15:
                          Kg(9, h);
                      }
                    } catch (oc) {
                      T(h, h.return, oc);
                    }
                    if (h === g) {
                      S = null;
                      break b;
                    }
                    var Db = h.sibling;
                    if (null !== Db) {
                      Db.return = h.return;
                      S = Db;
                      break b;
                    }
                    S = h.return;
                  }
                }
                W = e;
                $c();
                if (Rc && "function" === typeof Rc.onPostCommitFiberRoot) try {
                  Rc.onPostCommitFiberRoot(Qc, a);
                } catch (oc) {
                }
                d = true;
              }
              return d;
            } finally {
              C = c, V.transition = b;
            }
          }
          return false;
        }
        function ai(a, b, c) {
          b = Bf(c, b);
          b = Ef(a, b, 1);
          td(a, b);
          b = G();
          a = Gh(a, 1);
          null !== a && (Ec(a, 1, b), Ih(a, b));
        }
        function T(a, b, c) {
          if (3 === a.tag) ai(a, a, c);
          else for (; null !== b; ) {
            if (3 === b.tag) {
              ai(b, a, c);
              break;
            } else if (1 === b.tag) {
              var d = b.stateNode;
              if ("function" === typeof b.type.getDerivedStateFromError || "function" === typeof d.componentDidCatch && (null === If || !If.has(d))) {
                a = Bf(c, a);
                a = Hf(b, a, 1);
                td(b, a);
                a = G();
                b = Gh(b, 1);
                null !== b && (Ec(b, 1, a), Ih(b, a));
                break;
              }
            }
            b = b.return;
          }
        }
        function Kf(a, b, c) {
          var d = a.pingCache;
          null !== d && d.delete(b);
          b = G();
          a.pingedLanes |= a.suspendedLanes & c;
          N === a && (Y & c) === c && (4 === P || 3 === P && (Y & 130023424) === Y && 500 > D() - Zg ? Ph(a, 0) : uh |= c);
          Ih(a, b);
        }
        function bi(a, b) {
          0 === b && (0 === (a.mode & 1) ? b = 1 : (b = wc, wc <<= 1, 0 === (wc & 130023424) && (wc = 4194304)));
          var c = G();
          a = Gh(a, b);
          null !== a && (Ec(a, b, c), Ih(a, c));
        }
        function vg(a) {
          var b = a.memoizedState, c = 0;
          null !== b && (c = b.retryLane);
          bi(a, c);
        }
        function Vg(a, b) {
          var c = 0;
          switch (a.tag) {
            case 13:
              var d = a.stateNode;
              var e = a.memoizedState;
              null !== e && (c = e.retryLane);
              break;
            case 19:
              d = a.stateNode;
              break;
            default:
              throw Error(n(314));
          }
          null !== d && d.delete(b);
          bi(a, c);
        }
        var Zh;
        Zh = function(a, b, c) {
          if (null !== a) if (a.memoizedProps !== b.pendingProps || z.current) F = true;
          else {
            if (0 === (a.lanes & c) && 0 === (b.flags & 128)) return F = false, Bg(a, b, c);
            F = 0 !== (a.flags & 131072) ? true : false;
          }
          else F = false, H && 0 !== (b.flags & 1048576) && Td(b, Md, b.index);
          b.lanes = 0;
          switch (b.tag) {
            case 2:
              var d = b.type;
              null !== a && (a.alternate = null, b.alternate = null, b.flags |= 2);
              a = b.pendingProps;
              var e = kc(b, x.current);
              md(b, c);
              e = Ne(null, b, d, a, e, c);
              var f = Se();
              b.flags |= 1;
              "object" === typeof e && null !== e && "function" === typeof e.render && void 0 === e.$$typeof ? (b.tag = 1, b.memoizedState = null, b.updateQueue = null, A(d) ? (f = true, pc(b)) : f = false, b.memoizedState = null !== e.state && void 0 !== e.state ? e.state : null, qd(b), e.updater = Ed, b.stateNode = e, e._reactInternals = b, Id(b, d, a, c), b = lg(null, b, d, true, f, c)) : (b.tag = 0, H && f && Ud(b), Q(null, b, e, c), b = b.child);
              return b;
            case 16:
              d = b.elementType;
              a: {
                null !== a && (a.alternate = null, b.alternate = null, b.flags |= 2);
                a = b.pendingProps;
                e = d._init;
                d = e(d._payload);
                b.type = d;
                e = b.tag = ci(d);
                a = dd(d, a);
                switch (e) {
                  case 0:
                    b = gg(null, b, d, a, c);
                    break a;
                  case 1:
                    b = kg(
                      null,
                      b,
                      d,
                      a,
                      c
                    );
                    break a;
                  case 11:
                    b = bg(null, b, d, a, c);
                    break a;
                  case 14:
                    b = dg(null, b, d, dd(d.type, a), c);
                    break a;
                }
                throw Error(n(306, d, ""));
              }
              return b;
            case 0:
              return d = b.type, e = b.pendingProps, e = b.elementType === d ? e : dd(d, e), gg(a, b, d, e, c);
            case 1:
              return d = b.type, e = b.pendingProps, e = b.elementType === d ? e : dd(d, e), kg(a, b, d, e, c);
            case 3:
              a: {
                mg(b);
                if (null === a) throw Error(n(387));
                d = b.pendingProps;
                f = b.memoizedState;
                e = f.element;
                rd(a, b);
                xd(b, d, null, c);
                var g = b.memoizedState;
                d = g.element;
                if (Va && f.isDehydrated) if (f = {
                  element: d,
                  isDehydrated: false,
                  cache: g.cache,
                  pendingSuspenseBoundaries: g.pendingSuspenseBoundaries,
                  transitions: g.transitions
                }, b.updateQueue.baseState = f, b.memoizedState = f, b.flags & 256) {
                  e = Error(n(423));
                  b = ng(a, b, d, c, e);
                  break a;
                } else if (d !== e) {
                  e = Error(n(424));
                  b = ng(a, b, d, c, e);
                  break a;
                } else for (Va && (Xd = Ob(b.stateNode.containerInfo), Wd = b, H = true, Zd = null, Yd = false), c = se(b, null, d, c), b.child = c; c; ) c.flags = c.flags & -3 | 4096, c = c.sibling;
                else {
                  ge();
                  if (d === e) {
                    b = cg(a, b, c);
                    break a;
                  }
                  Q(a, b, d, c);
                }
                b = b.child;
              }
              return b;
            case 5:
              return Ae(b), null === a && de(b), d = b.type, e = b.pendingProps, f = null !== a ? a.memoizedProps : null, g = e.children, Na(d, e) ? g = null : null !== f && Na(d, f) && (b.flags |= 32), jg(a, b), Q(a, b, g, c), b.child;
            case 6:
              return null === a && de(b), null;
            case 13:
              return rg(a, b, c);
            case 4:
              return ye(b, b.stateNode.containerInfo), d = b.pendingProps, null === a ? b.child = re(b, null, d, c) : Q(a, b, d, c), b.child;
            case 11:
              return d = b.type, e = b.pendingProps, e = b.elementType === d ? e : dd(d, e), bg(a, b, d, e, c);
            case 7:
              return Q(a, b, b.pendingProps, c), b.child;
            case 8:
              return Q(a, b, b.pendingProps.children, c), b.child;
            case 12:
              return Q(
                a,
                b,
                b.pendingProps.children,
                c
              ), b.child;
            case 10:
              a: {
                d = b.type._context;
                e = b.pendingProps;
                f = b.memoizedProps;
                g = e.value;
                jd(b, d, g);
                if (null !== f) if (Uc(f.value, g)) {
                  if (f.children === e.children && !z.current) {
                    b = cg(a, b, c);
                    break a;
                  }
                } else for (f = b.child, null !== f && (f.return = b); null !== f; ) {
                  var h = f.dependencies;
                  if (null !== h) {
                    g = f.child;
                    for (var k = h.firstContext; null !== k; ) {
                      if (k.context === d) {
                        if (1 === f.tag) {
                          k = sd(-1, c & -c);
                          k.tag = 2;
                          var l = f.updateQueue;
                          if (null !== l) {
                            l = l.shared;
                            var m = l.pending;
                            null === m ? k.next = k : (k.next = m.next, m.next = k);
                            l.pending = k;
                          }
                        }
                        f.lanes |= c;
                        k = f.alternate;
                        null !== k && (k.lanes |= c);
                        ld(f.return, c, b);
                        h.lanes |= c;
                        break;
                      }
                      k = k.next;
                    }
                  } else if (10 === f.tag) g = f.type === b.type ? null : f.child;
                  else if (18 === f.tag) {
                    g = f.return;
                    if (null === g) throw Error(n(341));
                    g.lanes |= c;
                    h = g.alternate;
                    null !== h && (h.lanes |= c);
                    ld(g, c, b);
                    g = f.sibling;
                  } else g = f.child;
                  if (null !== g) g.return = f;
                  else for (g = f; null !== g; ) {
                    if (g === b) {
                      g = null;
                      break;
                    }
                    f = g.sibling;
                    if (null !== f) {
                      f.return = g.return;
                      g = f;
                      break;
                    }
                    g = g.return;
                  }
                  f = g;
                }
                Q(a, b, e.children, c);
                b = b.child;
              }
              return b;
            case 9:
              return e = b.type, d = b.pendingProps.children, md(b, c), e = nd(e), d = d(e), b.flags |= 1, Q(a, b, d, c), b.child;
            case 14:
              return d = b.type, e = dd(d, b.pendingProps), e = dd(d.type, e), dg(a, b, d, e, c);
            case 15:
              return fg(a, b, b.type, b.pendingProps, c);
            case 17:
              return d = b.type, e = b.pendingProps, e = b.elementType === d ? e : dd(d, e), null !== a && (a.alternate = null, b.alternate = null, b.flags |= 2), b.tag = 1, A(d) ? (a = true, pc(b)) : a = false, md(b, c), Gd(b, d, e), Id(b, d, e, c), lg(null, b, d, true, a, c);
            case 19:
              return Ag(a, b, c);
            case 22:
              return hg(a, b, c);
          }
          throw Error(n(156, b.tag));
        };
        function Kh(a, b) {
          return Ic(a, b);
        }
        function di(a, b, c, d) {
          this.tag = a;
          this.key = c;
          this.sibling = this.child = this.return = this.stateNode = this.type = this.elementType = null;
          this.index = 0;
          this.ref = null;
          this.pendingProps = b;
          this.dependencies = this.memoizedState = this.updateQueue = this.memoizedProps = null;
          this.mode = d;
          this.subtreeFlags = this.flags = 0;
          this.deletions = null;
          this.childLanes = this.lanes = 0;
          this.alternate = null;
        }
        function ae(a, b, c, d) {
          return new di(a, b, c, d);
        }
        function eg(a) {
          a = a.prototype;
          return !(!a || !a.isReactComponent);
        }
        function ci(a) {
          if ("function" === typeof a) return eg(a) ? 1 : 0;
          if (void 0 !== a && null !== a) {
            a = a.$$typeof;
            if (a === ma) return 11;
            if (a === pa) return 14;
          }
          return 2;
        }
        function me(a, b) {
          var c = a.alternate;
          null === c ? (c = ae(a.tag, b, a.key, a.mode), c.elementType = a.elementType, c.type = a.type, c.stateNode = a.stateNode, c.alternate = a, a.alternate = c) : (c.pendingProps = b, c.type = a.type, c.flags = 0, c.subtreeFlags = 0, c.deletions = null);
          c.flags = a.flags & 14680064;
          c.childLanes = a.childLanes;
          c.lanes = a.lanes;
          c.child = a.child;
          c.memoizedProps = a.memoizedProps;
          c.memoizedState = a.memoizedState;
          c.updateQueue = a.updateQueue;
          b = a.dependencies;
          c.dependencies = null === b ? null : { lanes: b.lanes, firstContext: b.firstContext };
          c.sibling = a.sibling;
          c.index = a.index;
          c.ref = a.ref;
          return c;
        }
        function oe(a, b, c, d, e, f) {
          var g = 2;
          d = a;
          if ("function" === typeof a) eg(a) && (g = 1);
          else if ("string" === typeof a) g = 5;
          else a: switch (a) {
            case ha:
              return qe(c.children, e, f, b);
            case ia:
              g = 8;
              e |= 8;
              break;
            case ja:
              return a = ae(12, c, b, e | 2), a.elementType = ja, a.lanes = f, a;
            case na:
              return a = ae(13, c, b, e), a.elementType = na, a.lanes = f, a;
            case oa:
              return a = ae(19, c, b, e), a.elementType = oa, a.lanes = f, a;
            case ra:
              return sg(c, e, f, b);
            default:
              if ("object" === typeof a && null !== a) switch (a.$$typeof) {
                case ka:
                  g = 10;
                  break a;
                case la:
                  g = 9;
                  break a;
                case ma:
                  g = 11;
                  break a;
                case pa:
                  g = 14;
                  break a;
                case qa:
                  g = 16;
                  d = null;
                  break a;
              }
              throw Error(n(130, null == a ? a : typeof a, ""));
          }
          b = ae(g, c, b, e);
          b.elementType = a;
          b.type = d;
          b.lanes = f;
          return b;
        }
        function qe(a, b, c, d) {
          a = ae(7, a, d, b);
          a.lanes = c;
          return a;
        }
        function sg(a, b, c, d) {
          a = ae(22, a, d, b);
          a.elementType = ra;
          a.lanes = c;
          a.stateNode = {};
          return a;
        }
        function ne(a, b, c) {
          a = ae(6, a, null, b);
          a.lanes = c;
          return a;
        }
        function pe(a, b, c) {
          b = ae(4, null !== a.children ? a.children : [], a.key, b);
          b.lanes = c;
          b.stateNode = { containerInfo: a.containerInfo, pendingChildren: null, implementation: a.implementation };
          return b;
        }
        function ei(a, b, c, d, e) {
          this.tag = b;
          this.containerInfo = a;
          this.finishedWork = this.pingCache = this.current = this.pendingChildren = null;
          this.timeoutHandle = Ra;
          this.callbackNode = this.pendingContext = this.context = null;
          this.callbackPriority = 0;
          this.eventTimes = Dc(0);
          this.expirationTimes = Dc(-1);
          this.entangledLanes = this.finishedLanes = this.mutableReadLanes = this.expiredLanes = this.pingedLanes = this.suspendedLanes = this.pendingLanes = 0;
          this.entanglements = Dc(0);
          this.identifierPrefix = d;
          this.onRecoverableError = e;
          Va && (this.mutableSourceEagerHydrationData = null);
        }
        function fi(a, b, c, d, e, f, g, h, k) {
          a = new ei(a, b, c, h, k);
          1 === b ? (b = 1, true === f && (b |= 8)) : b = 0;
          f = ae(3, null, null, b);
          a.current = f;
          f.stateNode = a;
          f.memoizedState = { element: d, isDehydrated: c, cache: null, transitions: null, pendingSuspenseBoundaries: null };
          qd(f);
          return a;
        }
        function gi(a) {
          if (!a) return ic;
          a = a._reactInternals;
          a: {
            if (wa(a) !== a || 1 !== a.tag) throw Error(n(170));
            var b = a;
            do {
              switch (b.tag) {
                case 3:
                  b = b.stateNode.context;
                  break a;
                case 1:
                  if (A(b.type)) {
                    b = b.stateNode.__reactInternalMemoizedMergedChildContext;
                    break a;
                  }
              }
              b = b.return;
            } while (null !== b);
            throw Error(n(171));
          }
          if (1 === a.tag) {
            var c = a.type;
            if (A(c)) return nc(a, c, b);
          }
          return b;
        }
        function hi(a) {
          var b = a._reactInternals;
          if (void 0 === b) {
            if ("function" === typeof a.render) throw Error(n(188));
            a = Object.keys(a).join(",");
            throw Error(n(268, a));
          }
          a = Aa(b);
          return null === a ? null : a.stateNode;
        }
        function ii(a, b) {
          a = a.memoizedState;
          if (null !== a && null !== a.dehydrated) {
            var c = a.retryLane;
            a.retryLane = 0 !== c && c < b ? c : b;
          }
        }
        function ji(a, b) {
          ii(a, b);
          (a = a.alternate) && ii(a, b);
        }
        function ki(a) {
          a = Aa(a);
          return null === a ? null : a.stateNode;
        }
        function li() {
          return null;
        }
        exports2.attemptContinuousHydration = function(a) {
          if (13 === a.tag) {
            var b = G();
            Dd(a, 134217728, b);
            ji(a, 134217728);
          }
        };
        exports2.attemptDiscreteHydration = function(a) {
          if (13 === a.tag) {
            var b = G();
            Dd(a, 1, b);
            ji(a, 1);
          }
        };
        exports2.attemptHydrationAtCurrentPriority = function(a) {
          if (13 === a.tag) {
            var b = G(), c = Cd(a);
            Dd(a, c, b);
            ji(a, c);
          }
        };
        exports2.attemptSynchronousHydration = function(a) {
          switch (a.tag) {
            case 3:
              var b = a.stateNode;
              if (b.current.memoizedState.isDehydrated) {
                var c = xc(b.pendingLanes);
                0 !== c && (Gc(b, c | 1), Ih(b, D()), 0 === (W & 6) && (yh(), $c()));
              }
              break;
            case 13:
              var d = G();
              Vh(function() {
                return Dd(a, 1, d);
              });
              ji(a, 1);
          }
        };
        exports2.batchedUpdates = function(a, b) {
          var c = W;
          W |= 1;
          try {
            return a(b);
          } finally {
            W = c, 0 === W && (yh(), Wc && $c());
          }
        };
        exports2.createComponentSelector = function(a) {
          return { $$typeof: eh, value: a };
        };
        exports2.createContainer = function(a, b, c, d, e, f, g) {
          return fi(a, b, false, null, c, d, e, f, g);
        };
        exports2.createHasPseudoClassSelector = function(a) {
          return { $$typeof: fh, value: a };
        };
        exports2.createHydrationContainer = function(a, b, c, d, e, f, g, h, k) {
          a = fi(c, d, true, a, e, f, g, h, k);
          a.context = gi(null);
          c = a.current;
          d = G();
          e = Cd(c);
          f = sd(d, e);
          f.callback = void 0 !== b && null !== b ? b : null;
          td(c, f);
          a.current.lanes = e;
          Ec(a, e, d);
          Ih(a, d);
          return a;
        };
        exports2.createPortal = function(a, b, c) {
          var d = 3 < arguments.length && void 0 !== arguments[3] ? arguments[3] : null;
          return { $$typeof: fa, key: null == d ? null : "" + d, children: a, containerInfo: b, implementation: c };
        };
        exports2.createRoleSelector = function(a) {
          return { $$typeof: gh, value: a };
        };
        exports2.createTestNameSelector = function(a) {
          return { $$typeof: hh, value: a };
        };
        exports2.createTextSelector = function(a) {
          return { $$typeof: ih, value: a };
        };
        exports2.deferredUpdates = function(a) {
          var b = C, c = V.transition;
          try {
            return V.transition = null, C = 16, a();
          } finally {
            C = b, V.transition = c;
          }
        };
        exports2.discreteUpdates = function(a, b, c, d, e) {
          var f = C, g = V.transition;
          try {
            return V.transition = null, C = 1, a(b, c, d, e);
          } finally {
            C = f, V.transition = g, 0 === W && yh();
          }
        };
        exports2.findAllNodes = oh;
        exports2.findBoundingRects = function(a, b) {
          if (!bb) throw Error(n(363));
          b = oh(a, b);
          a = [];
          for (var c = 0; c < b.length; c++) a.push(db(b[c]));
          for (b = a.length - 1; 0 < b; b--) {
            c = a[b];
            for (var d = c.x, e = d + c.width, f = c.y, g = f + c.height, h = b - 1; 0 <= h; h--) if (b !== h) {
              var k = a[h], l = k.x, m = l + k.width, r = k.y, q = r + k.height;
              if (d >= l && f >= r && e <= m && g <= q) {
                a.splice(b, 1);
                break;
              } else if (!(d !== l || c.width !== k.width || q < f || r > g)) {
                r > f && (k.height += r - f, k.y = f);
                q < g && (k.height = g - r);
                a.splice(b, 1);
                break;
              } else if (!(f !== r || c.height !== k.height || m < d || l > e)) {
                l > d && (k.width += l - d, k.x = d);
                m < e && (k.width = e - l);
                a.splice(b, 1);
                break;
              }
            }
          }
          return a;
        };
        exports2.findHostInstance = hi;
        exports2.findHostInstanceWithNoPortals = function(a) {
          a = ya(a);
          a = null !== a ? Ca(a) : null;
          return null === a ? null : a.stateNode;
        };
        exports2.findHostInstanceWithWarning = function(a) {
          return hi(a);
        };
        exports2.flushControlled = function(a) {
          var b = W;
          W |= 1;
          var c = V.transition, d = C;
          try {
            V.transition = null, C = 1, a();
          } finally {
            C = d, V.transition = c, W = b, 0 === W && (yh(), $c());
          }
        };
        exports2.flushPassiveEffects = Mh;
        exports2.flushSync = Vh;
        exports2.focusWithin = function(a, b) {
          if (!bb) throw Error(n(363));
          a = kh(a);
          b = nh(a, b);
          b = Array.from(b);
          for (a = 0; a < b.length; ) {
            var c = b[a++];
            if (!fb(c)) {
              if (5 === c.tag && hb(c.stateNode)) return true;
              for (c = c.child; null !== c; ) b.push(c), c = c.sibling;
            }
          }
          return false;
        };
        exports2.getCurrentUpdatePriority = function() {
          return C;
        };
        exports2.getFindAllNodesFailureDescription = function(a, b) {
          if (!bb) throw Error(n(363));
          var c = 0, d = [];
          a = [kh(a), 0];
          for (var e = 0; e < a.length; ) {
            var f = a[e++], g = a[e++], h = b[g];
            if (5 !== f.tag || !fb(f)) {
              if (lh(f, h) && (d.push(mh(h)), g++, g > c && (c = g)), g < b.length) for (f = f.child; null !== f; ) a.push(f, g), f = f.sibling;
            }
          }
          if (c < b.length) {
            for (a = []; c < b.length; c++) a.push(mh(b[c]));
            return "findAllNodes was able to match part of the selector:\n  " + (d.join(" > ") + "\n\nNo matching component was found for:\n  ") + a.join(" > ");
          }
          return null;
        };
        exports2.getPublicRootInstance = function(a) {
          a = a.current;
          if (!a.child) return null;
          switch (a.child.tag) {
            case 5:
              return Ea(a.child.stateNode);
            default:
              return a.child.stateNode;
          }
        };
        exports2.injectIntoDevTools = function(a) {
          a = { bundleType: a.bundleType, version: a.version, rendererPackageName: a.rendererPackageName, rendererConfig: a.rendererConfig, overrideHookState: null, overrideHookStateDeletePath: null, overrideHookStateRenamePath: null, overrideProps: null, overridePropsDeletePath: null, overridePropsRenamePath: null, setErrorHandler: null, setSuspenseHandler: null, scheduleUpdate: null, currentDispatcherRef: da.ReactCurrentDispatcher, findHostInstanceByFiber: ki, findFiberByHostInstance: a.findFiberByHostInstance || li, findHostInstancesForRefresh: null, scheduleRefresh: null, scheduleRoot: null, setRefreshHandler: null, getCurrentFiber: null, reconcilerVersion: "18.1.0" };
          if ("undefined" === typeof __REACT_DEVTOOLS_GLOBAL_HOOK__) a = false;
          else {
            var b = __REACT_DEVTOOLS_GLOBAL_HOOK__;
            if (b.isDisabled || !b.supportsFiber) a = true;
            else {
              try {
                Qc = b.inject(a), Rc = b;
              } catch (c) {
              }
              a = b.checkDCE ? true : false;
            }
          }
          return a;
        };
        exports2.isAlreadyRendering = function() {
          return false;
        };
        exports2.observeVisibleRects = function(a, b, c, d) {
          if (!bb) throw Error(n(363));
          a = oh(a, b);
          var e = ib(a, c, d).disconnect;
          return { disconnect: function() {
            e();
          } };
        };
        exports2.registerMutableSourceForHydration = function(a, b) {
          var c = b._getVersion;
          c = c(b._source);
          null == a.mutableSourceEagerHydrationData ? a.mutableSourceEagerHydrationData = [b, c] : a.mutableSourceEagerHydrationData.push(b, c);
        };
        exports2.runWithPriority = function(a, b) {
          var c = C;
          try {
            return C = a, b();
          } finally {
            C = c;
          }
        };
        exports2.shouldError = function() {
          return null;
        };
        exports2.shouldSuspend = function() {
          return false;
        };
        exports2.updateContainer = function(a, b, c, d) {
          var e = b.current, f = G(), g = Cd(e);
          c = gi(c);
          null === b.context ? b.context = c : b.pendingContext = c;
          b = sd(f, g);
          b.payload = { element: a };
          d = void 0 === d ? null : d;
          null !== d && (b.callback = d);
          td(e, b);
          a = Dd(e, g, f);
          null !== a && vd(a, e, g);
          return g;
        };
        return exports2;
      };
    }
  });

  // node_modules/react-reconciler/index.js
  var require_react_reconciler = __commonJS({
    "node_modules/react-reconciler/index.js"(exports, module) {
      "use strict";
      if (true) {
        module.exports = require_react_reconciler_production_min();
      } else {
        module.exports = null;
      }
    }
  });

  // node_modules/@react-facet/dom-fiber/dist/types.js
  var require_types2 = __commonJS({
    "node_modules/@react-facet/dom-fiber/dist/types.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.isElementContainer = void 0;
      var isElementContainer = (value) => {
        return "children" in value;
      };
      exports.isElementContainer = isElementContainer;
    }
  });

  // node_modules/react-reconciler/cjs/react-reconciler-constants.production.min.js
  var require_react_reconciler_constants_production_min = __commonJS({
    "node_modules/react-reconciler/cjs/react-reconciler-constants.production.min.js"(exports) {
      "use strict";
      exports.ConcurrentRoot = 1;
      exports.ContinuousEventPriority = 4;
      exports.DefaultEventPriority = 16;
      exports.DiscreteEventPriority = 1;
      exports.IdleEventPriority = 536870912;
      exports.LegacyRoot = 0;
    }
  });

  // node_modules/react-reconciler/constants.js
  var require_constants = __commonJS({
    "node_modules/react-reconciler/constants.js"(exports, module) {
      "use strict";
      if (true) {
        module.exports = require_react_reconciler_constants_production_min();
      } else {
        module.exports = null;
      }
    }
  });

  // node_modules/@react-facet/dom-fiber/dist/setupAttributes.js
  var require_setupAttributes = __commonJS({
    "node_modules/@react-facet/dom-fiber/dist/setupAttributes.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.setupAttributeUpdate = exports.setupViewBoxUpdate = exports.setupTextUpdate = exports.setupSrcUpdate = exports.setupValueUpdate = exports.setupRowsUpdate = exports.setupMaxLengthUpdate = exports.setupIdUpdate = exports.setupClassUpdate = exports.setupStyleUpdate = void 0;
      var core_1 = require_dist();
      var setupStyleUpdate = (styleProp, style, styleUnsubscribers) => {
        for (const key in styleProp) {
          const value = styleProp[key];
          if (value !== void 0) {
            if ((0, core_1.isFacet)(value)) {
              styleUnsubscribers.set(key, value.observe((value2) => {
                style[key] = value2;
              }));
            } else {
              style[key] = value;
            }
          }
        }
      };
      exports.setupStyleUpdate = setupStyleUpdate;
      var setupClassUpdate = (className, element) => {
        const htmlElement = element;
        if ((0, core_1.isFacet)(className)) {
          return className.observe((className2) => {
            htmlElement.className = className2 !== void 0 ? className2 : "";
          });
        } else {
          htmlElement.className = className !== void 0 ? className : "";
        }
      };
      exports.setupClassUpdate = setupClassUpdate;
      var setupIdUpdate = (id, element) => {
        if ((0, core_1.isFacet)(id)) {
          return id.observe((id2) => {
            element.id = id2 !== void 0 ? id2 : "";
          });
        } else {
          element.id = id !== void 0 ? id : "";
        }
      };
      exports.setupIdUpdate = setupIdUpdate;
      var setupMaxLengthUpdate = (maxLength, element) => {
        if ((0, core_1.isFacet)(maxLength)) {
          return maxLength.observe((maxLength2) => {
            const textElement = element;
            textElement.maxLength = maxLength2 !== void 0 ? maxLength2 : Number.MAX_SAFE_INTEGER;
          });
        } else {
          const textElement = element;
          textElement.maxLength = maxLength !== void 0 ? maxLength : Number.MAX_SAFE_INTEGER;
        }
      };
      exports.setupMaxLengthUpdate = setupMaxLengthUpdate;
      var setupRowsUpdate = (rows, element) => {
        if ((0, core_1.isFacet)(rows)) {
          return rows.observe((rows2) => {
            const textElement = element;
            textElement.rows = rows2 !== void 0 ? rows2 : Number.MAX_SAFE_INTEGER;
          });
        } else {
          const textElement = element;
          textElement.rows = rows !== void 0 ? rows : Number.MAX_SAFE_INTEGER;
        }
      };
      exports.setupRowsUpdate = setupRowsUpdate;
      var updateValue = (element, value) => {
        const inputElement = element;
        if (inputElement.type === "number" && isNaN(Number(value)))
          return;
        if (value !== void 0) {
          inputElement.value = value;
          inputElement.setAttribute("value", value);
        } else {
          inputElement.value = "";
          inputElement.removeAttribute("value");
        }
      };
      var setupValueUpdate = (value, element) => {
        if ((0, core_1.isFacet)(value)) {
          return value.observe((value2) => updateValue(element, value2));
        } else {
          updateValue(element, value);
        }
      };
      exports.setupValueUpdate = setupValueUpdate;
      var setupSrcUpdate = (src, element) => {
        if ((0, core_1.isFacet)(src)) {
          return src.observe((src2) => {
            const textElement = element;
            textElement.src = src2 !== void 0 ? src2 : "";
          });
        } else {
          const textElement = element;
          textElement.src = src !== void 0 ? src : "";
        }
      };
      exports.setupSrcUpdate = setupSrcUpdate;
      var setupTextUpdate = (text, element) => {
        if ((0, core_1.isFacet)(text)) {
          return text.observe((text2) => {
            const textElement = element;
            textElement.nodeValue = text2 !== void 0 ? text2 : "";
          });
        } else {
          const textElement = element;
          textElement.nodeValue = text !== void 0 ? text : "";
        }
      };
      exports.setupTextUpdate = setupTextUpdate;
      var setupViewBoxUpdate = (viewBox, element) => {
        if ((0, core_1.isFacet)(viewBox)) {
          return viewBox.observe((value) => {
            if (value !== void 0) {
              element.setAttributeNS(null, "viewBox", value);
            } else {
              element.removeAttributeNS(null, "viewBox");
            }
          });
        } else {
          if (viewBox !== void 0) {
            element.setAttributeNS(null, "viewBox", viewBox);
          } else {
            element.removeAttributeNS(null, "viewBox");
          }
        }
      };
      exports.setupViewBoxUpdate = setupViewBoxUpdate;
      var setupAttributeUpdate = (attribute, value, element) => {
        if ((0, core_1.isFacet)(value)) {
          return value.observe((value2) => {
            if (value2 === true) {
              element.setAttribute(attribute, "");
            } else if (value2 === false) {
              element.removeAttribute(attribute);
            } else if (value2 !== void 0) {
              element.setAttribute(attribute, value2);
            } else {
              element.removeAttribute(attribute);
            }
          });
        } else {
          if (value === true) {
            element.setAttribute(attribute, "");
          } else if (value === false) {
            element.removeAttribute(attribute);
          } else if (value !== void 0) {
            element.setAttribute(attribute, value);
          } else {
            element.removeAttribute(attribute);
          }
        }
      };
      exports.setupAttributeUpdate = setupAttributeUpdate;
    }
  });

  // node_modules/@react-facet/dom-fiber/dist/setupHostConfig.js
  var require_setupHostConfig = __commonJS({
    "node_modules/@react-facet/dom-fiber/dist/setupHostConfig.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.isTextElement = exports.setupHostConfig = void 0;
      var types_1 = require_types2();
      var constants_1 = require_constants();
      var core_1 = require_dist();
      var setupAttributes_1 = require_setupAttributes();
      var setupHostConfig = () => ({
        isPrimaryRenderer: true,
        supportsMutation: true,
        supportsPersistence: false,
        supportsHydration: false,
        supportsMicrotasks: true,
        scheduleMicrotask: typeof queueMicrotask === "function" ? queueMicrotask : (callback) => Promise.resolve(null).then(callback).catch((error) => {
          setTimeout(() => {
            throw error;
          });
        }),
        getCurrentEventPriority: () => {
          return constants_1.DefaultEventPriority;
        },
        getInstanceFromNode: () => {
          return null;
        },
        beforeActiveInstanceBlur: () => {
        },
        afterActiveInstanceBlur: () => {
        },
        prepareScopeUpdate: () => {
        },
        getInstanceFromScope: () => null,
        detachDeletedInstance: () => {
        },
        clearContainer: () => false,
        /**
         * We need to support setting up the host config in an environment where window is not available globally yet
         * Ex: screenshot testing
         */
        scheduleTimeout: typeof window !== "undefined" ? window.setTimeout : (handler, timeout) => window.setTimeout(handler, timeout),
        /**
         * We need to support setting up the host config in an environment where window is not available globally yet
         * Ex: screenshot testing
         */
        cancelTimeout: typeof window !== "undefined" ? window.clearTimeout : (id) => window.clearTimeout(id),
        noTimeout: noop,
        preparePortalMount: function() {
        },
        getRootHostContext: function() {
          return EMPTY;
        },
        getChildHostContext: function() {
          return EMPTY;
        },
        shouldSetTextContent: function() {
          return false;
        },
        createTextInstance: function(newText) {
          return {
            element: document.createTextNode(newText)
          };
        },
        createInstance: function(externalType, newProps) {
          var _a;
          if (externalType === "fast-text") {
            const element2 = document.createTextNode("");
            return {
              children: /* @__PURE__ */ new Set(),
              element: element2,
              text: (0, setupAttributes_1.setupTextUpdate)(newProps.text, element2)
            };
          }
          const typeHTML = (_a = fastTypeMapHTML[externalType]) !== null && _a !== void 0 ? _a : externalType;
          const typeSVG = fastTypeMapSVG[externalType];
          const element = typeSVG !== void 0 ? document.createElementNS("http://www.w3.org/2000/svg", typeSVG) : document.createElement(typeHTML);
          let style;
          let styleUnsubscribers;
          if (newProps.style !== void 0) {
            style = element.style;
            styleUnsubscribers = /* @__PURE__ */ new Map();
            (0, setupAttributes_1.setupStyleUpdate)(newProps.style, style, styleUnsubscribers);
          }
          if (newProps.dangerouslySetInnerHTML !== void 0) {
            element.innerHTML = newProps.dangerouslySetInnerHTML.__html;
          }
          if (newProps.onClick) {
            element.addEventListener("click", newProps.onClick);
          }
          if (newProps.onAuxClick) {
            element.addEventListener("auxclick", newProps.onAuxClick);
          }
          if (newProps.onFocus) {
            element.addEventListener("focus", newProps.onFocus);
          }
          if (newProps.onBlur) {
            element.addEventListener("blur", newProps.onBlur);
          }
          if (newProps.onMouseDown) {
            element.addEventListener("mousedown", newProps.onMouseDown);
          }
          if (newProps.onMouseMove) {
            element.addEventListener("mousemove", newProps.onMouseMove);
          }
          if (newProps.onMouseUp) {
            element.addEventListener("mouseup", newProps.onMouseUp);
          }
          if (newProps.onTouchStart) {
            element.addEventListener("touchstart", newProps.onTouchStart);
          }
          if (newProps.onTouchMove) {
            element.addEventListener("touchmove", newProps.onTouchMove);
          }
          if (newProps.onTouchEnd) {
            element.addEventListener("touchend", newProps.onTouchEnd);
          }
          if (newProps.onMouseEnter) {
            element.addEventListener("mouseenter", newProps.onMouseEnter);
          }
          if (newProps.onMouseLeave) {
            element.addEventListener("mouseleave", newProps.onMouseLeave);
          }
          if (newProps.onKeyPress) {
            element.addEventListener("keypress", newProps.onKeyPress);
          }
          if (newProps.onKeyDown) {
            element.addEventListener("keydown", newProps.onKeyDown);
          }
          if (newProps.onKeyUp) {
            element.addEventListener("keyup", newProps.onKeyUp);
          }
          return {
            element,
            styleUnsubscribers,
            style,
            children: /* @__PURE__ */ new Set(),
            className: newProps.className !== void 0 ? (0, setupAttributes_1.setupClassUpdate)(newProps.className, element) : void 0,
            id: newProps.id !== void 0 ? (0, setupAttributes_1.setupIdUpdate)(newProps.id, element) : void 0,
            autoPlay: newProps.autoPlay !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("autoplay", newProps.autoPlay, element) : void 0,
            loop: newProps.loop !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("loop", newProps.loop, element) : void 0,
            href: newProps.href !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("href", newProps.href, element) : void 0,
            target: newProps.target !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("target", newProps.target, element) : void 0,
            disabled: newProps.disabled !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("disabled", newProps.disabled, element) : void 0,
            maxLength: newProps.maxLength !== void 0 ? (0, setupAttributes_1.setupMaxLengthUpdate)(newProps.maxLength, element) : void 0,
            rows: newProps.rows !== void 0 ? (0, setupAttributes_1.setupRowsUpdate)(newProps.rows, element) : void 0,
            type: newProps.type !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("type", newProps.type, element) : void 0,
            value: newProps.value !== void 0 ? (0, setupAttributes_1.setupValueUpdate)(newProps.value, element) : void 0,
            src: newProps.src !== void 0 ? (0, setupAttributes_1.setupSrcUpdate)(newProps.src, element) : void 0,
            d: newProps.d !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("d", newProps.d, element) : void 0,
            fill: newProps.fill !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("fill", newProps.fill, element) : void 0,
            height: newProps.height !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("height", newProps.height, element) : void 0,
            stroke: newProps.stroke !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("stroke", newProps.stroke, element) : void 0,
            x: newProps.x !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("x", newProps.x, element) : void 0,
            width: newProps.width !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("width", newProps.width, element) : void 0,
            y: newProps.y !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("y", newProps.y, element) : void 0,
            cx: newProps.cx !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("cx", newProps.cx, element) : void 0,
            cy: newProps.cy !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("cy", newProps.cy, element) : void 0,
            r: newProps.r !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("r", newProps.r, element) : void 0,
            rx: newProps.rx !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("rx", newProps.rx, element) : void 0,
            ry: newProps.ry !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("ry", newProps.ry, element) : void 0,
            x1: newProps.x1 !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("x1", newProps.x1, element) : void 0,
            x2: newProps.x2 !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("x2", newProps.x2, element) : void 0,
            y1: newProps.y1 !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("y1", newProps.y1, element) : void 0,
            y2: newProps.y2 !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("y2", newProps.y2, element) : void 0,
            strokeWidth: newProps.strokeWidth !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("stroke-width", newProps.strokeWidth, element) : void 0,
            viewBox: newProps.viewBox !== void 0 ? (0, setupAttributes_1.setupViewBoxUpdate)(newProps.viewBox, element) : void 0,
            xLinkHref: newProps.xLinkHref !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("xlink:href", newProps.xLinkHref, element) : void 0,
            fillOpacity: newProps.fillOpacity !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("fill-opacity", newProps.fillOpacity, element) : void 0,
            strokeOpacity: newProps.strokeOpacity !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("stroke-opacity", newProps.strokeOpacity, element) : void 0,
            strokeLinecap: newProps.strokeLinecap !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("stroke-linecap", newProps.strokeLinecap, element) : void 0,
            strokeLinejoin: newProps.strokeLinejoin !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("stroke-linejoin", newProps.strokeLinejoin, element) : void 0,
            points: newProps.points !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("points", newProps.points, element) : void 0,
            offset: newProps.offset !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("offset", newProps.offset, element) : void 0,
            stopColor: newProps.stopColor !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("stop-color", newProps.stopColor, element) : void 0,
            stopOpacity: newProps.stopOpacity !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("stop-opacity", newProps.stopOpacity, element) : void 0,
            fontFamily: newProps.fontFamily !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("font-family", newProps.fontFamily, element) : void 0,
            fontSize: newProps.fontSize !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("font-size", newProps.fontSize, element) : void 0,
            ["data-droppable"]: newProps["data-droppable"] !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("data-droppable", newProps["data-droppable"], element) : void 0,
            ["data-narrate"]: newProps["data-narrate"] !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("data-narrate", newProps["data-narrate"], element) : void 0,
            ["data-narrate-as"]: newProps["data-narrate-as"] !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("data-narrate-as", newProps["data-narrate-as"], element) : void 0,
            ["data-narrate-before"]: newProps["data-narrate-before"] !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("data-narrate-before", newProps["data-narrate-before"], element) : void 0,
            ["data-narrate-after"]: newProps["data-narrate-after"] !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("data-narrate-after", newProps["data-narrate-after"], element) : void 0,
            ["data-testid"]: newProps["data-testid"] !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("data-testid", newProps["data-testid"], element) : void 0,
            ["data-x-ray"]: newProps["data-x-ray"] !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("data-x-ray", newProps["data-x-ray"], element) : void 0,
            cohinline: newProps.cohinline !== void 0 ? (0, setupAttributes_1.setupAttributeUpdate)("cohinline", newProps.cohinline, element) : void 0
          };
        },
        finalizeInitialChildren: function() {
          return false;
        },
        prepareForCommit: function() {
          return null;
        },
        resetAfterCommit: function() {
        },
        commitMount: function() {
        },
        prepareUpdate: function() {
          return true;
        },
        commitUpdate: function(instance, updatePayload, type, oldProps, newProps) {
          var _a, _b, _c, _d, _e, _f, _g, _h, _j, _k, _l, _m, _o, _p, _q, _r, _s, _t, _u, _v, _w, _x, _y, _z, _0, _1, _2, _3, _4, _5, _6, _7, _8, _9, _10, _11, _12, _13, _14, _15, _16, _17, _18, _19, _20, _21, _22, _23, _24, _25, _26;
          const { element: uncastElement } = instance;
          if (type === "fast-text") {
            const textElement = uncastElement;
            if (newProps.text !== oldProps.text) {
              (_a = instance.text) === null || _a === void 0 ? void 0 : _a.call(instance);
              instance.text = (0, setupAttributes_1.setupTextUpdate)(newProps.text, textElement);
            }
            return;
          }
          const element = uncastElement;
          if (newProps.style !== oldProps.style) {
            const style = instance.style || element.style;
            const styleUnsubscribers = instance.styleUnsubscribers || /* @__PURE__ */ new Map();
            instance.style = style;
            instance.styleUnsubscribers = styleUnsubscribers;
            const notNullStyle = style;
            const oldStyleProp = oldProps.style;
            const newStyleProp = newProps.style;
            if (oldStyleProp !== void 0) {
              for (const key in oldStyleProp) {
                const oldValue = oldStyleProp[key];
                const newValue = newStyleProp === null || newStyleProp === void 0 ? void 0 : newStyleProp[key];
                if (oldValue !== newValue || newStyleProp === void 0) {
                  if ((0, core_1.isFacet)(oldValue)) {
                    (_b = styleUnsubscribers.get(key)) === null || _b === void 0 ? void 0 : _b();
                  }
                }
              }
            }
            if (newStyleProp !== void 0) {
              for (const key in newStyleProp) {
                const oldValue = oldStyleProp === null || oldStyleProp === void 0 ? void 0 : oldStyleProp[key];
                const newValue = newStyleProp[key];
                if (oldValue !== newValue || oldStyleProp === void 0) {
                  if ((0, core_1.isFacet)(newValue)) {
                    styleUnsubscribers.set(key, newValue.observe((value) => {
                      notNullStyle[key] = value;
                    }));
                  } else {
                    notNullStyle[key] = newValue;
                  }
                }
              }
            }
          }
          if (newProps.dangerouslySetInnerHTML !== oldProps.dangerouslySetInnerHTML) {
            if (newProps.dangerouslySetInnerHTML !== void 0) {
              element.innerHTML = newProps.dangerouslySetInnerHTML.__html;
            } else {
              element.innerHTML = "";
            }
          }
          if (newProps.autoPlay !== oldProps.autoPlay) {
            (_c = instance.autoPlay) === null || _c === void 0 ? void 0 : _c.call(instance);
            if (newProps.autoPlay === void 0) {
              element.removeAttribute("autoplay");
            } else {
              instance.autoPlay = (0, setupAttributes_1.setupAttributeUpdate)("autoplay", newProps.autoPlay, element);
            }
          }
          if (newProps.className !== oldProps.className) {
            (_d = instance.className) === null || _d === void 0 ? void 0 : _d.call(instance);
            if (newProps.className === void 0) {
              element.className = "";
            } else {
              instance.className = (0, setupAttributes_1.setupClassUpdate)(newProps.className, element);
            }
          }
          if (newProps.d !== oldProps.d) {
            (_e = instance.d) === null || _e === void 0 ? void 0 : _e.call(instance);
            if (newProps.d === void 0) {
              element.removeAttribute("d");
            } else {
              instance.d = (0, setupAttributes_1.setupAttributeUpdate)("d", newProps.d, element);
            }
          }
          if (newProps["data-droppable"] !== oldProps["data-droppable"]) {
            (_f = instance["data-droppable"]) === null || _f === void 0 ? void 0 : _f.call(instance);
            if (newProps["data-droppable"] === void 0) {
              element.removeAttribute("data-droppable");
            } else {
              instance["data-droppable"] = (0, setupAttributes_1.setupAttributeUpdate)("data-droppable", newProps["data-droppable"], element);
            }
          }
          if (newProps["data-narrate"] !== oldProps["data-narrate"]) {
            (_g = instance["data-narrate"]) === null || _g === void 0 ? void 0 : _g.call(instance);
            if (newProps["data-narrate"] === void 0) {
              element.removeAttribute("data-narrate");
            } else {
              instance["data-narrate"] = (0, setupAttributes_1.setupAttributeUpdate)("data-narrate", newProps["data-narrate"], element);
            }
          }
          if (newProps["data-narrate-as"] !== oldProps["data-narrate-as"]) {
            (_h = instance["data-narrate-as"]) === null || _h === void 0 ? void 0 : _h.call(instance);
            if (newProps["data-narrate-as"] === void 0) {
              element.removeAttribute("data-narrate-as");
            } else {
              instance["data-narrate-as"] = (0, setupAttributes_1.setupAttributeUpdate)("data-narrate-as", newProps["data-narrate-as"], element);
            }
          }
          if (newProps["data-narrate-after"] !== oldProps["data-narrate-after"]) {
            (_j = instance["data-narrate-after"]) === null || _j === void 0 ? void 0 : _j.call(instance);
            if (newProps["data-narrate-after"] === void 0) {
              element.removeAttribute("data-narrate-after");
            } else {
              instance["data-narrate-after"] = (0, setupAttributes_1.setupAttributeUpdate)("data-narrate-after", newProps["data-narrate-after"], element);
            }
          }
          if (newProps["data-narrate-before"] !== oldProps["data-narrate-before"]) {
            (_k = instance["data-narrate-before"]) === null || _k === void 0 ? void 0 : _k.call(instance);
            if (newProps["data-narrate-before"] === void 0) {
              element.removeAttribute("data-narrate-before");
            } else {
              instance["data-narrate-before"] = (0, setupAttributes_1.setupAttributeUpdate)("data-narrate-before", newProps["data-narrate-before"], element);
            }
          }
          if (newProps["data-testid"] !== oldProps["data-testid"]) {
            (_l = instance["data-testid"]) === null || _l === void 0 ? void 0 : _l.call(instance);
            if (newProps["data-testid"] === void 0) {
              element.removeAttribute("data-testid");
            } else {
              instance["data-testid"] = (0, setupAttributes_1.setupAttributeUpdate)("data-testid", newProps["data-testid"], element);
            }
          }
          if (newProps["data-x-ray"] !== oldProps["data-x-ray"]) {
            (_m = instance["data-x-ray"]) === null || _m === void 0 ? void 0 : _m.call(instance);
            if (newProps["data-x-ray"] === void 0) {
              element.removeAttribute("data-x-ray");
            } else {
              instance["data-x-ray"] = (0, setupAttributes_1.setupAttributeUpdate)("data-x-ray", newProps["data-x-ray"], element);
            }
          }
          if (newProps.fill !== oldProps.fill) {
            (_o = instance.fill) === null || _o === void 0 ? void 0 : _o.call(instance);
            if (newProps.fill === void 0) {
              element.removeAttribute("fill");
            } else {
              instance.fill = (0, setupAttributes_1.setupAttributeUpdate)("fill", newProps.fill, element);
            }
          }
          if (newProps.id !== oldProps.id) {
            (_p = instance.id) === null || _p === void 0 ? void 0 : _p.call(instance);
            if (newProps.id === void 0) {
              element.id = "";
            } else {
              instance.id = (0, setupAttributes_1.setupIdUpdate)(newProps.id, element);
            }
          }
          if (newProps.loop !== oldProps.loop) {
            (_q = instance.loop) === null || _q === void 0 ? void 0 : _q.call(instance);
            if (newProps.loop === void 0) {
              element.removeAttribute("loop");
            } else {
              instance.loop = (0, setupAttributes_1.setupAttributeUpdate)("loop", newProps.loop, element);
            }
          }
          if (newProps.href !== oldProps.href) {
            (_r = instance.href) === null || _r === void 0 ? void 0 : _r.call(instance);
            if (newProps.href === void 0) {
              element.removeAttribute("href");
            } else {
              instance.href = (0, setupAttributes_1.setupAttributeUpdate)("href", newProps.href, element);
            }
          }
          if (newProps.target !== oldProps.target) {
            (_s = instance.target) === null || _s === void 0 ? void 0 : _s.call(instance);
            if (newProps.target === void 0) {
              element.removeAttribute("target");
            } else {
              instance.target = (0, setupAttributes_1.setupAttributeUpdate)("target", newProps.target, element);
            }
          }
          if (newProps.disabled !== oldProps.disabled) {
            (_t = instance.disabled) === null || _t === void 0 ? void 0 : _t.call(instance);
            if (newProps.disabled === void 0) {
              element.removeAttribute("disabled");
            } else {
              instance.disabled = (0, setupAttributes_1.setupAttributeUpdate)("disabled", newProps.disabled, element);
            }
          }
          if (newProps.height !== oldProps.height) {
            (_u = instance.height) === null || _u === void 0 ? void 0 : _u.call(instance);
            if (newProps.height === void 0) {
              element.removeAttribute("height");
            } else {
              instance.height = (0, setupAttributes_1.setupAttributeUpdate)("height", newProps.height, element);
            }
          }
          if (newProps.maxLength !== oldProps.maxLength) {
            (_v = instance.maxLength) === null || _v === void 0 ? void 0 : _v.call(instance);
            if (newProps.maxLength === void 0) {
              const textElement = element;
              textElement.removeAttribute("maxlength");
            } else {
              instance.maxLength = (0, setupAttributes_1.setupMaxLengthUpdate)(newProps.maxLength, element);
            }
          }
          if (newProps.rows !== oldProps.rows) {
            (_w = instance.rows) === null || _w === void 0 ? void 0 : _w.call(instance);
            if (newProps.rows === void 0) {
              const textElement = element;
              textElement.removeAttribute("rows");
            } else {
              instance.rows = (0, setupAttributes_1.setupRowsUpdate)(newProps.rows, element);
            }
          }
          if (newProps.stroke !== oldProps.stroke) {
            (_x = instance.stroke) === null || _x === void 0 ? void 0 : _x.call(instance);
            if (newProps.stroke === void 0) {
              element.removeAttribute("stroke");
            } else {
              instance.stroke = (0, setupAttributes_1.setupAttributeUpdate)("stroke", newProps.stroke, element);
            }
          }
          if (newProps.type !== oldProps.type) {
            (_y = instance.type) === null || _y === void 0 ? void 0 : _y.call(instance);
            if (newProps.type === void 0) {
              const textElement = element;
              textElement.removeAttribute("type");
            } else {
              instance.type = (0, setupAttributes_1.setupAttributeUpdate)("type", newProps.type, element);
            }
          }
          if (newProps.value !== oldProps.value) {
            (_z = instance.value) === null || _z === void 0 ? void 0 : _z.call(instance);
            if (newProps.value === void 0) {
              const textElement = element;
              textElement.removeAttribute("value");
            } else {
              instance.value = (0, setupAttributes_1.setupValueUpdate)(newProps.value, element);
            }
          }
          if (newProps.x !== oldProps.x) {
            (_0 = instance.x) === null || _0 === void 0 ? void 0 : _0.call(instance);
            if (newProps.x === void 0) {
              element.removeAttribute("x");
            } else {
              instance.x = (0, setupAttributes_1.setupAttributeUpdate)("x", newProps.x, element);
            }
          }
          if (newProps.width !== oldProps.width) {
            (_1 = instance.width) === null || _1 === void 0 ? void 0 : _1.call(instance);
            if (newProps.width === void 0) {
              element.removeAttribute("width");
            } else {
              instance.width = (0, setupAttributes_1.setupAttributeUpdate)("width", newProps.width, element);
            }
          }
          if (newProps.y !== oldProps.y) {
            (_2 = instance.y) === null || _2 === void 0 ? void 0 : _2.call(instance);
            if (newProps.y === void 0) {
              element.removeAttribute("y");
            } else {
              instance.y = (0, setupAttributes_1.setupAttributeUpdate)("y", newProps.y, element);
            }
          }
          if (newProps.cx !== oldProps.cx) {
            (_3 = instance.cx) === null || _3 === void 0 ? void 0 : _3.call(instance);
            if (newProps.cx === void 0) {
              element.removeAttribute("cx");
            } else {
              instance.cx = (0, setupAttributes_1.setupAttributeUpdate)("cx", newProps.cx, element);
            }
          }
          if (newProps.r !== oldProps.r) {
            (_4 = instance.r) === null || _4 === void 0 ? void 0 : _4.call(instance);
            if (newProps.r === void 0) {
              element.removeAttribute("r");
            } else {
              instance.r = (0, setupAttributes_1.setupAttributeUpdate)("r", newProps.r, element);
            }
          }
          if (newProps.cy !== oldProps.cy) {
            (_5 = instance.cy) === null || _5 === void 0 ? void 0 : _5.call(instance);
            if (newProps.cy === void 0) {
              element.removeAttribute("cy");
            } else {
              instance.cy = (0, setupAttributes_1.setupAttributeUpdate)("cy", newProps.cy, element);
            }
          }
          if (newProps.rx !== oldProps.rx) {
            (_6 = instance.rx) === null || _6 === void 0 ? void 0 : _6.call(instance);
            if (newProps.rx === void 0) {
              element.removeAttribute("rx");
            } else {
              instance.rx = (0, setupAttributes_1.setupAttributeUpdate)("rx", newProps.rx, element);
            }
          }
          if (newProps.ry !== oldProps.ry) {
            (_7 = instance.ry) === null || _7 === void 0 ? void 0 : _7.call(instance);
            if (newProps.ry === void 0) {
              element.removeAttribute("ry");
            } else {
              instance.ry = (0, setupAttributes_1.setupAttributeUpdate)("ry", newProps.ry, element);
            }
          }
          if (newProps.x1 !== oldProps.x1) {
            (_8 = instance.x1) === null || _8 === void 0 ? void 0 : _8.call(instance);
            if (newProps.x1 === void 0) {
              element.removeAttribute("x1");
            } else {
              instance.x1 = (0, setupAttributes_1.setupAttributeUpdate)("x1", newProps.x1, element);
            }
          }
          if (newProps.x2 !== oldProps.x2) {
            (_9 = instance.x2) === null || _9 === void 0 ? void 0 : _9.call(instance);
            if (newProps.x2 === void 0) {
              element.removeAttribute("x2");
            } else {
              instance.x2 = (0, setupAttributes_1.setupAttributeUpdate)("x2", newProps.x2, element);
            }
          }
          if (newProps.y1 !== oldProps.y1) {
            (_10 = instance.y1) === null || _10 === void 0 ? void 0 : _10.call(instance);
            if (newProps.y1 === void 0) {
              element.removeAttribute("y1");
            } else {
              instance.y1 = (0, setupAttributes_1.setupAttributeUpdate)("y1", newProps.y1, element);
            }
          }
          if (newProps.y2 !== oldProps.y2) {
            (_11 = instance.y2) === null || _11 === void 0 ? void 0 : _11.call(instance);
            if (newProps.y2 === void 0) {
              element.removeAttribute("y2");
            } else {
              instance.y2 = (0, setupAttributes_1.setupAttributeUpdate)("y2", newProps.y2, element);
            }
          }
          if (newProps.strokeWidth !== oldProps.strokeWidth) {
            (_12 = instance.strokeWidth) === null || _12 === void 0 ? void 0 : _12.call(instance);
            if (newProps.strokeWidth === void 0) {
              element.removeAttribute("strokeWidth");
            } else {
              instance.strokeWidth = (0, setupAttributes_1.setupAttributeUpdate)("stroke-width", newProps.strokeWidth, element);
            }
          }
          if (newProps.viewBox !== oldProps.viewBox) {
            (_13 = instance.viewBox) === null || _13 === void 0 ? void 0 : _13.call(instance);
            if (newProps.viewBox === void 0) {
              element.removeAttribute("viewBox");
            } else {
              instance.viewBox = (0, setupAttributes_1.setupViewBoxUpdate)(newProps.viewBox, element);
            }
          }
          if (newProps.xLinkHref !== oldProps.xLinkHref) {
            (_14 = instance.xLinkHref) === null || _14 === void 0 ? void 0 : _14.call(instance);
            if (newProps.xLinkHref === void 0) {
              element.removeAttribute("xlink:href");
            } else {
              instance.xLinkHref = (0, setupAttributes_1.setupAttributeUpdate)("xlink:href", newProps.xLinkHref, element);
            }
          }
          if (newProps.fillOpacity !== oldProps.fillOpacity) {
            (_15 = instance.fillOpacity) === null || _15 === void 0 ? void 0 : _15.call(instance);
            if (newProps.fillOpacity === void 0) {
              element.removeAttribute("fill-opacity");
            } else {
              instance.fillOpacity = (0, setupAttributes_1.setupAttributeUpdate)("fill-opacity", newProps.fillOpacity, element);
            }
          }
          if (newProps.strokeOpacity !== oldProps.strokeOpacity) {
            (_16 = instance.strokeOpacity) === null || _16 === void 0 ? void 0 : _16.call(instance);
            if (newProps.strokeOpacity === void 0) {
              element.removeAttribute("stroke-opacity");
            } else {
              instance.strokeOpacity = (0, setupAttributes_1.setupAttributeUpdate)("stroke-opacity", newProps.strokeOpacity, element);
            }
          }
          if (newProps.strokeLinecap !== oldProps.strokeLinecap) {
            (_17 = instance.strokeLinecap) === null || _17 === void 0 ? void 0 : _17.call(instance);
            if (newProps.strokeLinecap === void 0) {
              element.removeAttribute("stroke-linecap");
            } else {
              instance.strokeLinecap = (0, setupAttributes_1.setupAttributeUpdate)("stroke-linecap", newProps.strokeLinecap, element);
            }
          }
          if (newProps.strokeLinejoin !== oldProps.strokeLinejoin) {
            (_18 = instance.strokeLinejoin) === null || _18 === void 0 ? void 0 : _18.call(instance);
            if (newProps.strokeLinejoin === void 0) {
              element.removeAttribute("stroke-linejoin");
            } else {
              instance.strokeLinejoin = (0, setupAttributes_1.setupAttributeUpdate)("stroke-linejoin", newProps.strokeLinejoin, element);
            }
          }
          if (newProps.points !== oldProps.points) {
            (_19 = instance.points) === null || _19 === void 0 ? void 0 : _19.call(instance);
            if (newProps.points === void 0) {
              element.removeAttribute("points");
            } else {
              instance.points = (0, setupAttributes_1.setupAttributeUpdate)("points", newProps.points, element);
            }
          }
          if (newProps.offset !== oldProps.offset) {
            (_20 = instance.offset) === null || _20 === void 0 ? void 0 : _20.call(instance);
            if (newProps.offset === void 0) {
              element.removeAttribute("offset");
            } else {
              instance.offset = (0, setupAttributes_1.setupAttributeUpdate)("offset", newProps.offset, element);
            }
          }
          if (newProps.stopColor !== oldProps.stopColor) {
            (_21 = instance.stopColor) === null || _21 === void 0 ? void 0 : _21.call(instance);
            if (newProps.stopColor === void 0) {
              element.removeAttribute("stop-color");
            } else {
              instance.stopColor = (0, setupAttributes_1.setupAttributeUpdate)("stop-color", newProps.stopColor, element);
            }
          }
          if (newProps.stopOpacity !== oldProps.stopOpacity) {
            (_22 = instance.stopOpacity) === null || _22 === void 0 ? void 0 : _22.call(instance);
            if (newProps.stopOpacity === void 0) {
              element.removeAttribute("stop-opacity");
            } else {
              instance.stopOpacity = (0, setupAttributes_1.setupAttributeUpdate)("stop-opacity", newProps.stopOpacity, element);
            }
          }
          if (newProps.fontFamily !== oldProps.fontFamily) {
            (_23 = instance.fontFamily) === null || _23 === void 0 ? void 0 : _23.call(instance);
            if (newProps.fontFamily === void 0) {
              element.removeAttribute("font-family");
            } else {
              instance.fontFamily = (0, setupAttributes_1.setupAttributeUpdate)("font-family", newProps.fontFamily, element);
            }
          }
          if (newProps.fontSize !== oldProps.fontSize) {
            (_24 = instance.fontSize) === null || _24 === void 0 ? void 0 : _24.call(instance);
            if (newProps.fontSize === void 0) {
              element.removeAttribute("font-size");
            } else {
              instance.fontSize = (0, setupAttributes_1.setupAttributeUpdate)("font-size", newProps.fontSize, element);
            }
          }
          if (newProps.src !== oldProps.src) {
            (_25 = instance.src) === null || _25 === void 0 ? void 0 : _25.call(instance);
            if (newProps.src === void 0) {
              const textElement = element;
              textElement.removeAttribute("src");
            } else {
              instance.src = (0, setupAttributes_1.setupSrcUpdate)(newProps.src, element);
            }
          }
          if (newProps.cohinline !== oldProps.cohinline) {
            (_26 = instance.cohinline) === null || _26 === void 0 ? void 0 : _26.call(instance);
            if (newProps.cohinline === void 0) {
              element.removeAttribute("cohinline");
            } else {
              instance.cohinline = (0, setupAttributes_1.setupAttributeUpdate)("cohinline", newProps.cohinline, element);
            }
          }
          if (newProps.onClick !== oldProps.onClick) {
            if (oldProps.onClick)
              element.removeEventListener("click", oldProps.onClick);
            if (newProps.onClick)
              element.addEventListener("click", newProps.onClick);
          }
          if (newProps.onAuxClick !== oldProps.onAuxClick) {
            if (oldProps.onAuxClick)
              element.removeEventListener("auxclick", oldProps.onAuxClick);
            if (newProps.onAuxClick)
              element.addEventListener("auxclick", newProps.onAuxClick);
          }
          if (newProps.onFocus !== oldProps.onFocus) {
            if (oldProps.onFocus)
              element.removeEventListener("focus", oldProps.onFocus);
            if (newProps.onFocus)
              element.addEventListener("focus", newProps.onFocus);
          }
          if (newProps.onBlur !== oldProps.onBlur) {
            if (oldProps.onBlur)
              element.removeEventListener("blur", oldProps.onBlur);
            if (newProps.onBlur)
              element.addEventListener("blur", newProps.onBlur);
          }
          if (newProps.onMouseDown !== oldProps.onMouseDown) {
            if (oldProps.onMouseDown)
              element.removeEventListener("mousedown", oldProps.onMouseDown);
            if (newProps.onMouseDown)
              element.addEventListener("mousedown", newProps.onMouseDown);
          }
          if (newProps.onMouseMove !== oldProps.onMouseMove) {
            if (oldProps.onMouseMove)
              element.removeEventListener("mousemove", oldProps.onMouseMove);
            if (newProps.onMouseMove)
              element.addEventListener("mousemove", newProps.onMouseMove);
          }
          if (newProps.onMouseEnter !== oldProps.onMouseEnter) {
            if (oldProps.onMouseEnter)
              element.removeEventListener("mouseenter", oldProps.onMouseEnter);
            if (newProps.onMouseEnter)
              element.addEventListener("mouseenter", newProps.onMouseEnter);
          }
          if (newProps.onMouseLeave !== oldProps.onMouseLeave) {
            if (oldProps.onMouseLeave)
              element.removeEventListener("mouseleave", oldProps.onMouseLeave);
            if (newProps.onMouseLeave)
              element.addEventListener("mouseleave", newProps.onMouseLeave);
          }
          if (newProps.onMouseUp !== oldProps.onMouseUp) {
            if (oldProps.onMouseUp)
              element.removeEventListener("mouseup", oldProps.onMouseUp);
            if (newProps.onMouseUp)
              element.addEventListener("mouseup", newProps.onMouseUp);
          }
          if (newProps.onTouchStart !== oldProps.onTouchStart) {
            if (oldProps.onTouchStart)
              element.removeEventListener("touchstart", oldProps.onTouchStart);
            if (newProps.onTouchStart)
              element.addEventListener("touchstart", newProps.onTouchStart);
          }
          if (newProps.onTouchMove !== oldProps.onTouchMove) {
            if (oldProps.onTouchMove)
              element.removeEventListener("touchmove", oldProps.onTouchMove);
            if (newProps.onTouchMove)
              element.addEventListener("touchmove", newProps.onTouchMove);
          }
          if (newProps.onTouchEnd !== oldProps.onTouchEnd) {
            if (oldProps.onTouchEnd)
              element.removeEventListener("touchend", oldProps.onTouchEnd);
            if (newProps.onTouchEnd)
              element.addEventListener("touchend", newProps.onTouchEnd);
          }
          if (newProps.onTouchMove !== oldProps.onTouchMove) {
            if (oldProps.onTouchMove)
              element.removeEventListener("touchmove", oldProps.onTouchMove);
            if (newProps.onTouchMove)
              element.addEventListener("touchmove", newProps.onTouchMove);
          }
          if (newProps.onTouchEnd !== oldProps.onTouchEnd) {
            if (oldProps.onTouchEnd)
              element.removeEventListener("touchend", oldProps.onTouchEnd);
            if (newProps.onTouchEnd)
              element.addEventListener("touchend", newProps.onTouchEnd);
          }
          if (newProps.onKeyPress !== oldProps.onKeyPress) {
            if (oldProps.onKeyPress)
              element.removeEventListener("keypress", oldProps.onKeyPress);
            if (newProps.onKeyPress)
              element.addEventListener("keypress", newProps.onKeyPress);
          }
          if (newProps.onKeyDown !== oldProps.onKeyDown) {
            if (oldProps.onKeyDown)
              element.removeEventListener("keydown", oldProps.onKeyDown);
            if (newProps.onKeyDown)
              element.addEventListener("keydown", newProps.onKeyDown);
          }
          if (newProps.onKeyUp !== oldProps.onKeyUp) {
            if (oldProps.onKeyUp)
              element.removeEventListener("keyup", oldProps.onKeyUp);
            if (newProps.onKeyUp)
              element.addEventListener("keyup", newProps.onKeyUp);
          }
        },
        commitTextUpdate: function(textInstance, oldText, newText) {
          textInstance.element.nodeValue = newText;
        },
        appendInitialChild: function(parent, child) {
          if ((0, types_1.isElementContainer)(child)) {
            parent.children.add(child);
          }
          parent.element.appendChild(child.element);
        },
        appendChildToContainer: function(parent, child) {
          if ((0, types_1.isElementContainer)(child)) {
            parent.children.add(child);
          }
          parent.element.appendChild(child.element);
        },
        appendChild: function(parentInstance, child) {
          if ((0, types_1.isElementContainer)(child)) {
            parentInstance.children.add(child);
          }
          parentInstance.element.appendChild(child.element);
        },
        insertBefore: function(parentInstance, child, beforeChild) {
          if ((0, types_1.isElementContainer)(child)) {
            parentInstance.children.add(child);
          }
          parentInstance.element.insertBefore(child.element, beforeChild.element);
        },
        removeChild: function(parentInstance, child) {
          if ((0, types_1.isElementContainer)(child)) {
            cleanupElementContainer(parentInstance, child);
          }
          parentInstance.element.removeChild(child.element);
        },
        insertInContainerBefore: function(container2, child, beforeChild) {
          if ((0, types_1.isElementContainer)(child)) {
            container2.children.add(child);
          }
          container2.element.insertBefore(child.element, beforeChild.element);
        },
        removeChildFromContainer: function(container2, child) {
          if ((0, types_1.isElementContainer)(child)) {
            cleanupElementContainer(container2, child);
          }
          container2.element.removeChild(child.element);
        },
        resetTextContent: function(instance) {
          instance.element.textContent = "";
        },
        getPublicInstance: function(instance) {
          return instance.element;
        },
        hideInstance(instance) {
          var _a, _b;
          if ((0, exports.isTextElement)(instance.element)) {
            if (instance.text) {
              instance.text();
            }
            instance.element.nodeValue = "";
            return;
          }
          (_a = instance.styleUnsubscribers) === null || _a === void 0 ? void 0 : _a.forEach((unsubscribe) => unsubscribe());
          (_b = instance.styleUnsubscribers) === null || _b === void 0 ? void 0 : _b.clear();
          instance.element.style.display = "none";
        },
        unhideInstance(instance, props) {
          var _a;
          if ((0, exports.isTextElement)(instance.element)) {
            instance.text = (0, setupAttributes_1.setupTextUpdate)(props.text, instance.element);
            return;
          }
          if (props.style !== void 0) {
            (0, setupAttributes_1.setupStyleUpdate)(props.style, (_a = instance.style) !== null && _a !== void 0 ? _a : instance.element.style, instance.styleUnsubscribers);
          } else {
            instance.element.style.display = "";
          }
        }
      });
      exports.setupHostConfig = setupHostConfig;
      var isTextElement = (value) => {
        return value.style === null;
      };
      exports.isTextElement = isTextElement;
      var cleanupElementContainer = (parent, instance) => {
        var _a, _b, _c, _d, _e, _f, _g, _h, _j, _k, _l, _m, _o, _p, _q, _r, _s, _t, _u, _v, _w, _x, _y, _z, _0, _1, _2, _3, _4, _5, _6, _7, _8, _9, _10, _11, _12, _13, _14, _15, _16, _17, _18, _19, _20, _21, _22, _23, _24, _25, _26, _27;
        parent.children.delete(instance);
        (_a = instance.styleUnsubscribers) === null || _a === void 0 ? void 0 : _a.forEach((unsubscribe) => unsubscribe());
        (_b = instance.styleUnsubscribers) === null || _b === void 0 ? void 0 : _b.clear();
        instance.children.forEach(cleanupElementContainer);
        instance.children.clear();
        (_c = instance.className) === null || _c === void 0 ? void 0 : _c.call(instance);
        (_d = instance.cx) === null || _d === void 0 ? void 0 : _d.call(instance);
        (_e = instance.cy) === null || _e === void 0 ? void 0 : _e.call(instance);
        (_f = instance.d) === null || _f === void 0 ? void 0 : _f.call(instance);
        (_g = instance["data-droppable"]) === null || _g === void 0 ? void 0 : _g.call(instance);
        (_h = instance["data-narrate"]) === null || _h === void 0 ? void 0 : _h.call(instance);
        (_j = instance["data-narrate-as"]) === null || _j === void 0 ? void 0 : _j.call(instance);
        (_k = instance["data-narrate-after"]) === null || _k === void 0 ? void 0 : _k.call(instance);
        (_l = instance["data-narrate-before"]) === null || _l === void 0 ? void 0 : _l.call(instance);
        (_m = instance["data-testid"]) === null || _m === void 0 ? void 0 : _m.call(instance);
        (_o = instance["data-x-ray"]) === null || _o === void 0 ? void 0 : _o.call(instance);
        (_p = instance.fill) === null || _p === void 0 ? void 0 : _p.call(instance);
        (_q = instance.id) === null || _q === void 0 ? void 0 : _q.call(instance);
        (_r = instance.src) === null || _r === void 0 ? void 0 : _r.call(instance);
        (_s = instance.height) === null || _s === void 0 ? void 0 : _s.call(instance);
        (_t = instance.href) === null || _t === void 0 ? void 0 : _t.call(instance);
        (_u = instance.target) === null || _u === void 0 ? void 0 : _u.call(instance);
        (_v = instance.autoPlay) === null || _v === void 0 ? void 0 : _v.call(instance);
        (_w = instance.loop) === null || _w === void 0 ? void 0 : _w.call(instance);
        (_x = instance.disabled) === null || _x === void 0 ? void 0 : _x.call(instance);
        (_y = instance.maxLength) === null || _y === void 0 ? void 0 : _y.call(instance);
        (_z = instance.r) === null || _z === void 0 ? void 0 : _z.call(instance);
        (_0 = instance.rx) === null || _0 === void 0 ? void 0 : _0.call(instance);
        (_1 = instance.ry) === null || _1 === void 0 ? void 0 : _1.call(instance);
        (_2 = instance.rows) === null || _2 === void 0 ? void 0 : _2.call(instance);
        (_3 = instance.stroke) === null || _3 === void 0 ? void 0 : _3.call(instance);
        (_4 = instance.strokeWidth) === null || _4 === void 0 ? void 0 : _4.call(instance);
        (_5 = instance.type) === null || _5 === void 0 ? void 0 : _5.call(instance);
        (_6 = instance.text) === null || _6 === void 0 ? void 0 : _6.call(instance);
        (_7 = instance.value) === null || _7 === void 0 ? void 0 : _7.call(instance);
        (_8 = instance.x) === null || _8 === void 0 ? void 0 : _8.call(instance);
        (_9 = instance.x1) === null || _9 === void 0 ? void 0 : _9.call(instance);
        (_10 = instance.x2) === null || _10 === void 0 ? void 0 : _10.call(instance);
        (_11 = instance.width) === null || _11 === void 0 ? void 0 : _11.call(instance);
        (_12 = instance.y) === null || _12 === void 0 ? void 0 : _12.call(instance);
        (_13 = instance.y1) === null || _13 === void 0 ? void 0 : _13.call(instance);
        (_14 = instance.y2) === null || _14 === void 0 ? void 0 : _14.call(instance);
        (_15 = instance.viewBox) === null || _15 === void 0 ? void 0 : _15.call(instance);
        (_16 = instance.xLinkHref) === null || _16 === void 0 ? void 0 : _16.call(instance);
        (_17 = instance.fillOpacity) === null || _17 === void 0 ? void 0 : _17.call(instance);
        (_18 = instance.strokeOpacity) === null || _18 === void 0 ? void 0 : _18.call(instance);
        (_19 = instance.strokeLinecap) === null || _19 === void 0 ? void 0 : _19.call(instance);
        (_20 = instance.strokeLinejoin) === null || _20 === void 0 ? void 0 : _20.call(instance);
        (_21 = instance.points) === null || _21 === void 0 ? void 0 : _21.call(instance);
        (_22 = instance.offset) === null || _22 === void 0 ? void 0 : _22.call(instance);
        (_23 = instance.stopColor) === null || _23 === void 0 ? void 0 : _23.call(instance);
        (_24 = instance.stopOpacity) === null || _24 === void 0 ? void 0 : _24.call(instance);
        (_25 = instance.fontFamily) === null || _25 === void 0 ? void 0 : _25.call(instance);
        (_26 = instance.fontSize) === null || _26 === void 0 ? void 0 : _26.call(instance);
        (_27 = instance.cohinline) === null || _27 === void 0 ? void 0 : _27.call(instance);
      };
      var noop = () => {
      };
      var EMPTY = {};
      var fastTypeMapHTML = {
        "fast-a": "a",
        "fast-div": "div",
        "fast-p": "p",
        "fast-img": "img",
        "fast-input": "input",
        "fast-span": "span",
        "fast-textarea": "textarea",
        "fast-text": "span",
        a: "a",
        div: "div",
        p: "p",
        img: "img",
        textarea: "textarea",
        input: "input",
        style: "style"
      };
      var fastTypeMapSVG = {
        "fast-circle": "circle",
        "fast-ellipse": "ellipse",
        "fast-line": "line",
        "fast-path": "path",
        "fast-rect": "rect",
        "fast-svg": "svg",
        "fast-foreignObject": "foreignObject",
        "fast-use": "use",
        "fast-polyline": "polyline",
        "fast-polygon": "polygon",
        "fast-linearGradient": "linearGradient",
        "fast-radialGradient": "radialGradient",
        "fast-stop": "stop",
        "fast-svg-text": "text",
        "fast-pattern": "pattern",
        circle: "circle",
        ellipse: "ellipse",
        line: "line",
        path: "path",
        rect: "rect",
        svg: "svg",
        foreignObject: "foreignObject",
        symbol: "symbol",
        g: "g",
        use: "use",
        defs: "defs",
        polyline: "polyline",
        polygon: "polygon",
        linearGradient: "linearGradient",
        radialGradient: "radialGradient",
        stop: "stop",
        text: "text",
        pattern: "pattern"
      };
    }
  });

  // node_modules/@react-facet/dom-fiber/dist/createReconciler.js
  var require_createReconciler = __commonJS({
    "node_modules/@react-facet/dom-fiber/dist/createReconciler.js"(exports) {
      "use strict";
      var __importDefault = exports && exports.__importDefault || function(mod) {
        return mod && mod.__esModule ? mod : { "default": mod };
      };
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.createReconciler = void 0;
      var react_reconciler_1 = __importDefault(require_react_reconciler());
      var setupHostConfig_1 = require_setupHostConfig();
      var createReconciler = () => (0, react_reconciler_1.default)((0, setupHostConfig_1.setupHostConfig)());
      exports.createReconciler = createReconciler;
    }
  });

  // node_modules/@react-facet/dom-fiber/dist/createFiberRoot.js
  var require_createFiberRoot = __commonJS({
    "node_modules/@react-facet/dom-fiber/dist/createFiberRoot.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.createFiberRoot = void 0;
      var constants_1 = require_constants();
      var createFiberRoot = (reconcilerInstance) => (container2) => reconcilerInstance.createContainer({
        children: /* @__PURE__ */ new Set(),
        element: container2,
        styleUnsubscribers: /* @__PURE__ */ new Map(),
        style: container2.style
      }, constants_1.ConcurrentRoot, null, false, true, "", (error) => console.error("[@react-facet/dom-fiber]", error), null);
      exports.createFiberRoot = createFiberRoot;
    }
  });

  // node_modules/@react-facet/dom-fiber/dist/createPortal.js
  var require_createPortal = __commonJS({
    "node_modules/@react-facet/dom-fiber/dist/createPortal.js"(exports) {
      "use strict";
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.createPortal = void 0;
      var REACT_PORTAL_TYPE = /* @__PURE__ */ Symbol.for("react.portal");
      function createPortal(children, container2) {
        return {
          $$typeof: REACT_PORTAL_TYPE,
          key: null,
          implementation: null,
          children,
          containerInfo: {
            children: /* @__PURE__ */ new Set(),
            element: container2,
            styleUnsubscribers: /* @__PURE__ */ new Map(),
            style: container2.style
          }
        };
      }
      exports.createPortal = createPortal;
    }
  });

  // node_modules/@react-facet/dom-fiber/dist/index.js
  var require_dist2 = __commonJS({
    "node_modules/@react-facet/dom-fiber/dist/index.js"(exports) {
      "use strict";
      var __createBinding = exports && exports.__createBinding || (Object.create ? (function(o, m, k, k2) {
        if (k2 === void 0) k2 = k;
        var desc = Object.getOwnPropertyDescriptor(m, k);
        if (!desc || ("get" in desc ? !m.__esModule : desc.writable || desc.configurable)) {
          desc = { enumerable: true, get: function() {
            return m[k];
          } };
        }
        Object.defineProperty(o, k2, desc);
      }) : (function(o, m, k, k2) {
        if (k2 === void 0) k2 = k;
        o[k2] = m[k];
      }));
      var __exportStar = exports && exports.__exportStar || function(m, exports2) {
        for (var p in m) if (p !== "default" && !Object.prototype.hasOwnProperty.call(exports2, p)) __createBinding(exports2, m, p);
      };
      Object.defineProperty(exports, "__esModule", { value: true });
      exports.render = exports.createRoot = void 0;
      var createReconciler_1 = require_createReconciler();
      var createFiberRoot_1 = require_createFiberRoot();
      __exportStar(require_types2(), exports);
      __exportStar(require_createPortal(), exports);
      __exportStar(require_createFiberRoot(), exports);
      __exportStar(require_createReconciler(), exports);
      function createRoot2(container2) {
        if (container2 === null)
          throw new Error("HTML container cannot be null.");
        const reconcilerInstance = (0, createReconciler_1.createReconciler)();
        const root = (0, createFiberRoot_1.createFiberRoot)(reconcilerInstance)(container2);
        if (false) {
          reconcilerInstance.injectIntoDevTools({
            // 0: production, 1: development
            bundleType: 1,
            rendererPackageName: "@react-facet/dom-fiber",
            version: "0.4.0"
          });
        }
        return {
          render(children) {
            reconcilerInstance.updateContainer(children, root, null, () => {
            });
          },
          unmount() {
            reconcilerInstance.updateContainer(null, root, null, null);
          }
        };
      }
      exports.createRoot = createRoot2;
      function render(element, container2) {
        if (container2 === null)
          return () => {
          };
        const root = createRoot2(container2);
        root.render(element);
        return () => {
          root.unmount();
        };
      }
      exports.render = render;
    }
  });

  // node_modules/react/cjs/react-jsx-runtime.production.min.js
  var require_react_jsx_runtime_production_min = __commonJS({
    "node_modules/react/cjs/react-jsx-runtime.production.min.js"(exports) {
      "use strict";
      var f = require_react();
      var k = /* @__PURE__ */ Symbol.for("react.element");
      var l = /* @__PURE__ */ Symbol.for("react.fragment");
      var m = Object.prototype.hasOwnProperty;
      var n = f.__SECRET_INTERNALS_DO_NOT_USE_OR_YOU_WILL_BE_FIRED.ReactCurrentOwner;
      var p = { key: true, ref: true, __self: true, __source: true };
      function q(c, a, g) {
        var b, d = {}, e = null, h = null;
        void 0 !== g && (e = "" + g);
        void 0 !== a.key && (e = "" + a.key);
        void 0 !== a.ref && (h = a.ref);
        for (b in a) m.call(a, b) && !p.hasOwnProperty(b) && (d[b] = a[b]);
        if (c && c.defaultProps) for (b in a = c.defaultProps, a) void 0 === d[b] && (d[b] = a[b]);
        return { $$typeof: k, type: c, key: e, ref: h, props: d, _owner: n.current };
      }
      exports.Fragment = l;
      exports.jsx = q;
      exports.jsxs = q;
    }
  });

  // node_modules/react/jsx-runtime.js
  var require_jsx_runtime = __commonJS({
    "node_modules/react/jsx-runtime.js"(exports, module) {
      "use strict";
      if (true) {
        module.exports = require_react_jsx_runtime_production_min();
      } else {
        module.exports = null;
      }
    }
  });

  // src/navi-facet.tsx
  var import_react = __toESM(require_react());
  var import_core = __toESM(require_dist());
  var import_dom_fiber = __toESM(require_dist2());
  var import_jsx_runtime = __toESM(require_jsx_runtime());
  var dataFacet = (0, import_core.createFacet)({ initialValue: null });
  var lastPushAt = 0;
  var lastData = null;
  var STALE_MS = window.UT_NAVI_STALE_MS || 5e3;
  UT.onPageReady((d) => {
    if (d && d.page === "navi") {
      lastPushAt = Date.now();
      lastData = d;
      dataFacet.set(d);
    }
  });
  var ARROWS = {
    "\u76F4\u9032": "\u25B2",
    "\u5DE6\u6298": "\u21A9",
    "\u53F3\u6298": "\u21AA",
    "U\u30BF\u30FC\u30F3": "\u21BA",
    "\u5230\u7740": "\u25CE"
  };
  function fmtDist(m) {
    if (m == null) return "--";
    return m >= 1e3 ? (m / 1e3).toFixed(1) + " km" : Math.round(m) + " m";
  }
  function fmtEta(sec) {
    if (sec == null) return "--";
    if (sec < 60) return "\u7D04" + Math.max(1, Math.round(sec)) + "\u79D2";
    if (sec < 3600) return "\u7D04" + Math.round(sec / 60) + "\u5206";
    let h = Math.floor(sec / 3600);
    let m = Math.round(sec % 3600 / 60);
    if (m === 60) {
      h++;
      m = 0;
    }
    return m === 0 ? "\u7D04" + h + "\u6642\u9593" : "\u7D04" + h + "\u6642\u9593" + m + "\u5206";
  }
  function FacetText({ facet, className }) {
    const ref = (0, import_react.useRef)(null);
    (0, import_core.useFacetEffect)(
      (v) => {
        if (ref.current) ref.current.textContent = v;
      },
      [],
      [facet]
    );
    return /* @__PURE__ */ (0, import_jsx_runtime.jsx)("span", { ref, className });
  }
  function StateBanner() {
    const [banner, setBanner] = (0, import_react.useState)(null);
    (0, import_core.useFacetEffect)(
      (d) => {
        if (!d) {
          setBanner(null);
        } else if (d.driving && d.rerouted) {
          setBanner({ text: "\u30EB\u30FC\u30C8\u3092\u518D\u8A08\u7B97\u3057\u307E\u3057\u305F", cls: "banner reroute" });
        } else if (!d.driving && d.driveState === "arrived") {
          setBanner({ text: "\u76EE\u7684\u5730\u306B\u5230\u7740\u3057\u307E\u3057\u305F", cls: "banner arrived" });
        } else if (!d.driving && d.driveState === "ended") {
          setBanner({ text: "\u81EA\u52D5\u904B\u8EE2\u304C\u7D42\u4E86\u3057\u307E\u3057\u305F\uFF08\u76EE\u7684\u5730\u306B\u306F\u5230\u9054\u3057\u3066\u3044\u307E\u305B\u3093\uFF09", cls: "banner ended" });
        } else {
          setBanner(null);
        }
      },
      [],
      [dataFacet]
    );
    if (!banner) return null;
    return /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: banner.cls, children: banner.text });
  }
  function StaleWarn() {
    const [stale, setStale] = (0, import_react.useState)(false);
    (0, import_react.useEffect)(() => {
      const t = setInterval(() => {
        setStale(
          !!lastData && !!lastData.driving && lastPushAt > 0 && Date.now() - lastPushAt > STALE_MS
        );
      }, 1e3);
      return () => clearInterval(t);
    }, []);
    if (!stale) return null;
    return /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "banner stale", children: "\u30B5\u30FC\u30D0\u30FC\u304B\u3089\u306E\u30C7\u30FC\u30BF\u304C\u6B62\u307E\u3063\u3066\u3044\u307E\u3059\uFF08\u8868\u793A\u304C\u53E4\u3044\u53EF\u80FD\u6027\u304C\u3042\u308A\u307E\u3059\uFF09" });
  }
  function drawMap(canvas, data, prefs) {
    const ctx = canvas.getContext("2d");
    if (!ctx) return;
    const W = canvas.clientWidth;
    const H = canvas.clientHeight;
    if (!W || !H) return;
    const dpr = Math.min(2, window.devicePixelRatio || 1);
    const bw = Math.round(W * dpr);
    const bh = Math.round(H * dpr);
    if (canvas.width !== bw || canvas.height !== bh) {
      canvas.width = bw;
      canvas.height = bh;
    }
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, W, H);
    const pts = (data.route || []).slice();
    const vx = data.vehicleX;
    const vz = data.vehicleZ;
    const yawRad = (data.yaw || 0) * Math.PI / 180;
    const fwd = { x: -Math.sin(yawRad), z: Math.cos(yawRad) };
    let scale;
    let cxW;
    let czW;
    if (prefs.zoom === "full" || !pts.length) {
      let minX = vx;
      let maxX = vx;
      let minZ = vz;
      let maxZ = vz;
      pts.forEach((p) => {
        minX = Math.min(minX, p.x);
        maxX = Math.max(maxX, p.x);
        minZ = Math.min(minZ, p.z);
        maxZ = Math.max(maxZ, p.z);
      });
      const spanX = Math.max(30, maxX - minX);
      const spanZ = Math.max(30, maxZ - minZ);
      scale = Math.min(W / spanX, H / spanZ) * 0.92;
      cxW = (minX + maxX) / 2;
      czW = (minZ + maxZ) / 2;
    } else {
      const turnM = data.nextTurnM != null ? data.nextTurnM : 200;
      const span = Math.min(900, Math.max(90, turnM * 2.4, (data.speedKmh || 0) * 1.6));
      scale = Math.min(W, H) / span;
      const ahead = prefs.orient === "heading" ? span * 0.22 : 0;
      cxW = vx + fwd.x * ahead;
      czW = vz + fwd.z * ahead;
    }
    const project = (x, z) => {
      const dx = x - cxW;
      const dz = z - czW;
      if (prefs.orient === "heading") {
        const right = { x: -fwd.z, z: fwd.x };
        return [
          W / 2 + (dx * right.x + dz * right.z) * scale,
          H / 2 - (dx * fwd.x + dz * fwd.z) * scale
        ];
      }
      return [W / 2 + dx * scale, H / 2 + dz * scale];
    };
    if (pts.length) {
      const trace = () => {
        ctx.beginPath();
        const s = project(vx, vz);
        ctx.moveTo(s[0], s[1]);
        pts.forEach((p) => {
          const q = project(p.x, p.z);
          ctx.lineTo(q[0], q[1]);
        });
      };
      ctx.strokeStyle = "#10303F";
      ctx.lineWidth = 5.5;
      trace();
      ctx.stroke();
      ctx.strokeStyle = "#7FD4FF";
      ctx.lineWidth = 2.5;
      trace();
      ctx.stroke();
      const t = pts[pts.length - 1];
      const tp = project(t.x, t.z);
      ctx.strokeStyle = "#50E080";
      ctx.lineWidth = 1.5;
      ctx.beginPath();
      ctx.arc(tp[0], tp[1], 10, 0, Math.PI * 2);
      ctx.stroke();
      ctx.fillStyle = "#50E080";
      ctx.beginPath();
      ctx.arc(tp[0], tp[1], 5.5, 0, Math.PI * 2);
      ctx.fill();
      ctx.strokeStyle = "#FFFFFF";
      ctx.lineWidth = 1.5;
      ctx.beginPath();
      ctx.arc(tp[0], tp[1], 5.5, 0, Math.PI * 2);
      ctx.stroke();
      const mark = (idx, r, fill) => {
        if (idx == null || idx < 0 || idx >= pts.length) return;
        const q = project(pts[idx].x, pts[idx].z);
        ctx.fillStyle = fill;
        ctx.beginPath();
        ctx.arc(q[0], q[1], r, 0, Math.PI * 2);
        ctx.fill();
        ctx.strokeStyle = "#FFFFFF";
        ctx.lineWidth = 1.2;
        ctx.beginPath();
        ctx.arc(q[0], q[1], r, 0, Math.PI * 2);
        ctx.stroke();
      };
      mark(data.thenRouteIndex, 4, "#FFD070");
      mark(data.turnRouteIndex, 6, "#FFA040");
    }
    const c = project(vx, vz);
    const sf = prefs.orient === "heading" ? { x: 0, y: -1 } : { x: fwd.x, y: fwd.z };
    ctx.fillStyle = "#FFFFFF";
    ctx.beginPath();
    ctx.moveTo(c[0] + sf.x * 9, c[1] + sf.y * 9);
    ctx.lineTo(c[0] - sf.y * 6 - sf.x * 5, c[1] + sf.x * 6 - sf.y * 5);
    ctx.lineTo(c[0] + sf.y * 6 - sf.x * 5, c[1] - sf.x * 6 - sf.y * 5);
    ctx.closePath();
    ctx.fill();
  }
  function NaviMap() {
    const canvasRef = (0, import_react.useRef)(null);
    const dataRef = (0, import_react.useRef)(null);
    const [orient, setOrient] = (0, import_react.useState)("heading");
    const [zoom, setZoom] = (0, import_react.useState)("auto");
    const prefsRef = (0, import_react.useRef)({ orient, zoom });
    prefsRef.current = { orient, zoom };
    const redraw = () => {
      if (canvasRef.current && dataRef.current) {
        drawMap(canvasRef.current, dataRef.current, prefsRef.current);
      }
    };
    (0, import_core.useFacetEffect)(
      (d) => {
        dataRef.current = d;
        redraw();
      },
      [],
      [dataFacet]
    );
    (0, import_react.useEffect)(() => {
      redraw();
    }, [orient, zoom]);
    const lastMapSize = (0, import_react.useRef)({ w: -1, h: -1 });
    (0, import_react.useEffect)(() => {
      const cv = canvasRef.current;
      if (!cv) return;
      const check = () => {
        const w = cv.clientWidth;
        const h = cv.clientHeight;
        if (w !== lastMapSize.current.w || h !== lastMapSize.current.h) {
          lastMapSize.current = { w, h };
          redraw();
        }
      };
      if (typeof ResizeObserver !== "undefined") {
        const ro = new ResizeObserver(check);
        ro.observe(cv);
        return () => ro.disconnect();
      }
      window.addEventListener("resize", check);
      return () => window.removeEventListener("resize", check);
    }, []);
    return /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "map-wrap", children: [
      /* @__PURE__ */ (0, import_jsx_runtime.jsx)("canvas", { ref: canvasRef, id: "navimap", className: "map" }),
      /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "map-toggles", children: [
        /* @__PURE__ */ (0, import_jsx_runtime.jsx)("button", { onClick: () => setOrient(orient === "heading" ? "north" : "heading"), children: orient === "heading" ? "\u9032\u884C\u65B9\u5411" : "\u5317\u56FA\u5B9A" }),
        /* @__PURE__ */ (0, import_jsx_runtime.jsx)("button", { onClick: () => setZoom(zoom === "auto" ? "full" : "auto"), children: zoom === "auto" ? "\u81EA\u52D5\u30BA\u30FC\u30E0" : "\u5168\u4F53\u8868\u793A" })
      ] })
    ] });
  }
  function DestList() {
    const [included, setIncluded] = (0, import_react.useState)(false);
    const [dests, setDests] = (0, import_react.useState)([]);
    const [query, setQuery] = (0, import_react.useState)("");
    const lastJson = (0, import_react.useRef)("");
    (0, import_core.useFacetEffect)(
      (d) => {
        if (!d) return;
        const key = JSON.stringify([d.listIncluded, d.destinations]);
        if (key !== lastJson.current) {
          lastJson.current = key;
          setIncluded(!!d.listIncluded);
          setDests(d.destinations || []);
        }
      },
      [],
      [dataFacet]
    );
    if (!included) {
      return /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "dest-scroll", id: "dests", children: /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "notice-line muted", children: "\u300C\u76EE\u7684\u5730\u30EA\u30B9\u30C8\u3092\u66F4\u65B0\u300D\u3067\u5019\u88DC\u3092\u8868\u793A\u3057\u307E\u3059" }) });
    }
    const q = query.trim().toLowerCase();
    const rows = dests.map((e, i) => ({ e, i })).filter(({ e }) => !q || String(e.label || "").toLowerCase().includes(q));
    return /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "dest-wrap", children: [
      /* @__PURE__ */ (0, import_jsx_runtime.jsx)(
        "input",
        {
          className: "dest-search",
          type: "text",
          placeholder: "\u76EE\u7684\u5730\u3092\u691C\u7D22\uFF08\u540D\u524D\u306E\u4E00\u90E8\uFF09",
          value: query,
          onKeyUp: (ev) => setQuery(ev.target.value)
        }
      ),
      /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "dest-scroll", id: "dests", children: rows.length === 0 ? /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "notice-line muted", children: dests.length === 0 ? "\u76EE\u7684\u5730\u304C\u3042\u308A\u307E\u305B\u3093\uFF08\u99D0\u8ECA\u30D6\u30ED\u30C3\u30AF\u30FB\u99C5\u30FB\u69CB\u9020\u7269\u304C\u5019\u88DC\u306B\u306A\u308A\u307E\u3059\uFF09" : "\u691C\u7D22\u306B\u4E00\u81F4\u3059\u308B\u76EE\u7684\u5730\u304C\u3042\u308A\u307E\u305B\u3093" }) : rows.map(({ e, i }) => /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "row", children: [
        /* @__PURE__ */ (0, import_jsx_runtime.jsx)(
          "button",
          {
            className: "star",
            title: "\u304A\u6C17\u306B\u5165\u308A\u5207\u66FF",
            onClick: () => UT.action("fav", "", "", i),
            children: e.favorite ? "\u2605" : "\u2606"
          }
        ),
        /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "grow", children: [
          /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "title", children: [
            e.label,
            e.recent ? /* @__PURE__ */ (0, import_jsx_runtime.jsx)("span", { className: "tag", children: "\u6700\u8FD1" }) : null
          ] }),
          /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "detail", children: [
            "\u7D04" + fmtDist(e.distanceM) + " \u30FB ",
            e.routeKnown ? e.reachable ? /* @__PURE__ */ (0, import_jsx_runtime.jsx)("span", { style: { color: "#50E080" }, children: "\u5230\u9054\u53EF\u80FD" }) : /* @__PURE__ */ (0, import_jsx_runtime.jsx)("span", { style: { color: "#E05050" }, children: "\u5230\u9054\u4E0D\u53EF" + (e.failReason ? "\uFF08" + e.failReason + "\uFF09" : "") }) : /* @__PURE__ */ (0, import_jsx_runtime.jsx)("span", { className: "muted", children: "\u30EB\u30FC\u30C8\u672A\u8A08\u7B97" })
          ] })
        ] }),
        /* @__PURE__ */ (0, import_jsx_runtime.jsx)(
          "button",
          {
            disabled: e.routeKnown && !e.reachable,
            onClick: () => UT.action("go", "", "", i),
            children: "\u51FA\u767A"
          }
        )
      ] }, i)) })
    ] });
  }
  function App() {
    const defidText = (0, import_core.useFacetMap)((d) => d && d.definitionId || "", [], [dataFacet]);
    const messageText = (0, import_core.useFacetMap)((d) => d && d.message || "", [], [dataFacet]);
    const arrowText = (0, import_core.useFacetMap)(
      (d) => {
        if (!d) return "\u25B2";
        if (d.driving) return ARROWS[d.nextTurn] || "\u25B2";
        if (d.driveState === "arrived") return "\u25CE";
        return "\u25B2";
      },
      [],
      [dataFacet]
    );
    const turnText = (0, import_core.useFacetMap)(
      (d) => {
        if (!d) return "\u6848\u5185\u5F85\u6A5F\u4E2D";
        if (d.driving) return (d.nextTurn || "\u76F4\u9032") + " \u30FB " + fmtDist(d.nextTurnM);
        if (d.driveState === "arrived") return "\u5230\u7740\u3057\u307E\u3057\u305F";
        if (d.driveState === "ended") return "\u81EA\u52D5\u904B\u8EE2\u304C\u7D42\u4E86\u3057\u307E\u3057\u305F";
        return "\u6848\u5185\u5F85\u6A5F\u4E2D";
      },
      [],
      [dataFacet]
    );
    const thenText = (0, import_core.useFacetMap)(
      (d) => d && d.driving && d.thenTurn ? "\u305D\u306E\u5148: " + d.thenTurn + " \u30FB " + fmtDist(d.thenTurnM) : "",
      [],
      [dataFacet]
    );
    const thenDisplay = (0, import_core.useFacetMap)(
      (d) => d && d.driving && d.thenTurn ? "" : "none",
      [],
      [dataFacet]
    );
    const destLabelText = (0, import_core.useFacetMap)(
      (d) => {
        if (!d) return "";
        if (d.driving) return "\u76EE\u7684\u5730: " + (d.destLabel || "");
        return d.destLabel ? "\u76EE\u7684\u5730: " + d.destLabel : "\u53F3\u306E\u30EA\u30B9\u30C8\u304B\u3089\u76EE\u7684\u5730\u3092\u9078\u3093\u3067\u304F\u3060\u3055\u3044";
      },
      [],
      [dataFacet]
    );
    const remainText = (0, import_core.useFacetMap)(
      (d) => d && d.driving ? fmtDist(d.remainingM) : "--",
      [],
      [dataFacet]
    );
    const etaText = (0, import_core.useFacetMap)(
      (d) => d && d.driving ? fmtEta(d.etaSec) : "--",
      [],
      [dataFacet]
    );
    const speedText = (0, import_core.useFacetMap)(
      (d) => d && d.speedKmh != null ? String(d.speedKmh) : "--",
      [],
      [dataFacet]
    );
    const stateText = (0, import_core.useFacetMap)(
      (d) => {
        if (!d) return "--";
        if (d.driving) return "\u81EA\u52D5\u904B\u8EE2\u4E2D";
        if (d.driveState === "arrived") return "\u5230\u7740";
        if (d.driveState === "ended") return "\u7D42\u4E86\uFF08\u672A\u5230\u9054\uFF09";
        return "\u624B\u52D5/\u505C\u6B62";
      },
      [],
      [dataFacet]
    );
    const stopDisplay = (0, import_core.useFacetMap)(
      (d) => d && d.driving ? "" : "none",
      [],
      [dataFacet]
    );
    return /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "panel", children: [
      /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("header", { children: [
        /* @__PURE__ */ (0, import_jsx_runtime.jsx)("h1", { children: "\u30AB\u30FC\u30CA\u30D3" }),
        /* @__PURE__ */ (0, import_jsx_runtime.jsx)(FacetText, { facet: defidText, className: "sub" }),
        /* @__PURE__ */ (0, import_jsx_runtime.jsx)(FacetText, { facet: messageText, className: "sub gold-text" })
      ] }),
      /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("main", { children: [
        /* @__PURE__ */ (0, import_jsx_runtime.jsx)(StateBanner, {}),
        /* @__PURE__ */ (0, import_jsx_runtime.jsx)(StaleWarn, {}),
        /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "navi-grid", children: [
          /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "navi-left", children: [
            /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "turn-box", children: [
              /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "turn-arrow", children: /* @__PURE__ */ (0, import_jsx_runtime.jsx)(FacetText, { facet: arrowText }) }),
              /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "turn-dist", children: /* @__PURE__ */ (0, import_jsx_runtime.jsx)(FacetText, { facet: turnText }) }),
              /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "then-line", style: { display: thenDisplay }, children: /* @__PURE__ */ (0, import_jsx_runtime.jsx)(FacetText, { facet: thenText }) }),
              /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "muted", children: /* @__PURE__ */ (0, import_jsx_runtime.jsx)(FacetText, { facet: destLabelText }) })
            ] }),
            /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "stat-grid", children: [
              /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "stat", children: [
                /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "v", children: /* @__PURE__ */ (0, import_jsx_runtime.jsx)(FacetText, { facet: remainText }) }),
                /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "k", children: "\u6B8B\u308A\u8DDD\u96E2" })
              ] }),
              /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "stat", children: [
                /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "v", children: /* @__PURE__ */ (0, import_jsx_runtime.jsx)(FacetText, { facet: etaText }) }),
                /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "k", children: "\u5230\u7740\u4E88\u6E2C" })
              ] })
            ] }),
            /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "stat-grid", children: [
              /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "stat", children: [
                /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "v", children: /* @__PURE__ */ (0, import_jsx_runtime.jsx)(FacetText, { facet: speedText }) }),
                /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "k", children: "\u901F\u5EA6 km/h" })
              ] }),
              /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "stat", children: [
                /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "v", children: /* @__PURE__ */ (0, import_jsx_runtime.jsx)(FacetText, { facet: stateText }) }),
                /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "k", children: "\u72B6\u614B" })
              ] })
            ] }),
            /* @__PURE__ */ (0, import_jsx_runtime.jsx)(
              "button",
              {
                className: "danger",
                style: { display: stopDisplay },
                onClick: () => UT.action("stop"),
                children: "\u81EA\u52D5\u904B\u8EE2\u3092\u505C\u6B62"
              }
            ),
            /* @__PURE__ */ (0, import_jsx_runtime.jsx)("button", { onClick: () => UT.action("list"), children: "\u76EE\u7684\u5730\u30EA\u30B9\u30C8\u3092\u66F4\u65B0" })
          ] }),
          /* @__PURE__ */ (0, import_jsx_runtime.jsxs)("div", { className: "navi-right", children: [
            /* @__PURE__ */ (0, import_jsx_runtime.jsx)(NaviMap, {}),
            /* @__PURE__ */ (0, import_jsx_runtime.jsx)("div", { className: "muted", children: "\u76EE\u7684\u5730\uFF08\u30AF\u30EA\u30C3\u30AF\u3067\u81EA\u52D5\u904B\u8EE2\u958B\u59CB\u30FB\u2606\u3067\u304A\u6C17\u306B\u5165\u308A\uFF09" }),
            /* @__PURE__ */ (0, import_jsx_runtime.jsx)(DestList, {})
          ] })
        ] })
      ] }),
      /* @__PURE__ */ (0, import_jsx_runtime.jsx)("footer", { children: /* @__PURE__ */ (0, import_jsx_runtime.jsx)("button", { onClick: () => UT.action("close"), children: "\u9589\u3058\u308B" }) })
    ] });
  }
  var container = document.getElementById("facet-root");
  if (container) {
    (0, import_dom_fiber.createRoot)(container).render(/* @__PURE__ */ (0, import_jsx_runtime.jsx)(App, {}));
  }
})();
/*! Bundled license information:

react/cjs/react.production.min.js:
  (**
   * @license React
   * react.production.min.js
   *
   * Copyright (c) Facebook, Inc. and its affiliates.
   *
   * This source code is licensed under the MIT license found in the
   * LICENSE file in the root directory of this source tree.
   *)

scheduler/cjs/scheduler.production.min.js:
  (**
   * @license React
   * scheduler.production.min.js
   *
   * Copyright (c) Facebook, Inc. and its affiliates.
   *
   * This source code is licensed under the MIT license found in the
   * LICENSE file in the root directory of this source tree.
   *)

react-reconciler/cjs/react-reconciler.production.min.js:
  (**
   * @license React
   * react-reconciler.production.min.js
   *
   * Copyright (c) Facebook, Inc. and its affiliates.
   *
   * This source code is licensed under the MIT license found in the
   * LICENSE file in the root directory of this source tree.
   *)

react-reconciler/cjs/react-reconciler-constants.production.min.js:
  (**
   * @license React
   * react-reconciler-constants.production.min.js
   *
   * Copyright (c) Facebook, Inc. and its affiliates.
   *
   * This source code is licensed under the MIT license found in the
   * LICENSE file in the root directory of this source tree.
   *)

react/cjs/react-jsx-runtime.production.min.js:
  (**
   * @license React
   * react-jsx-runtime.production.min.js
   *
   * Copyright (c) Facebook, Inc. and its affiliates.
   *
   * This source code is licensed under the MIT license found in the
   * LICENSE file in the root directory of this source tree.
   *)
*/
